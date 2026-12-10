package fr.kubina.jarvis;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Random;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * L'hologramme de Jarvis, version 4 : rendu par la puce graphique du téléphone (OpenGL ES 3), plein écran.
 * Le même hologramme que sur le PC : sphère géodésique qui ondule, éclairs sur les liaisons, 2 000 particules
 * avec traînées, plasma au centre, anneaux orbitaux, couronne HUD, spectre de la voix, balayage radar,
 * onde de choc au toucher, « glitch » à chaque changement d'état, et une vraie lueur (bloom) sur 3 niveaux.
 * Il s'incline quand on penche le téléphone. Il dessine aussi le fond de l'écran.
 */
public class HoloGL extends GLSurfaceView implements GLSurfaceView.Renderer {

    public enum Etat { DEMARRAGE, REPOS, ECOUTE, REFLEXION, PAROLE, ERREUR }

    // ------------------------------------------------------------ état partagé avec l'interface
    private volatile Etat etat = Etat.DEMARRAGE;
    private volatile float volumeCible = 0f;
    private final float[] spectreCible = new float[48];
    private volatile float cibleX = 0f, cibleY = 0f;
    private volatile long ondeDepuis = 0;
    private volatile long glitchDepuis = 0;
    private volatile float centreCible = 0.30f;   // position verticale du centre (part de la hauteur)
    private volatile float tailleCible = 1.0f;

    // ------------------------------------------------------------ état du rendu (fil OpenGL)
    private final long debut = System.nanoTime();
    private long dernier = System.nanoTime();
    private float tv = 0f, volume = 0f, pense = 0f, incX = 0f, incY = 0f, centre = 0.30f, taille = 1f;
    private final float[] spectre = new float[48];
    private final float[] c1 = {0.16f, 0.66f, 0.82f}, c2 = {0.35f, 0.43f, 0.9f};
    private float echelleRendu = 0.8f;
    private float moyenneImage = 0.016f;

    public HoloGL(Context c) {
        super(c);
        setEGLContextClientVersion(3);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_CONTINUOUSLY);
    }

    // ================================================================ commandes (depuis l'interface)
    public void setEtat(Etat e) {
        if (e != etat) {
            etat = e;
            glitchDepuis = System.nanoTime();
        }
    }

    public Etat getEtat() { return etat; }

    public void setNiveauMicro(float rmsDb) {
        volumeCible = Math.max(0f, Math.min(1f, (rmsDb + 2f) / 12f));
    }

    public void setSpectre(float[] bandes) {
        synchronized (spectreCible) {
            System.arraycopy(bandes, 0, spectreCible, 0, Math.min(bandes.length, spectreCible.length));
        }
    }

    public void setInclinaison(float gx, float gy) {
        cibleX = Math.max(-1f, Math.min(1f, gx / 9.81f));
        cibleY = Math.max(-1f, Math.min(1f, (gy - 6.5f) / 9.81f));
    }

    public void onde() { ondeDepuis = System.nanoTime(); }

    /** Place l'hologramme : centre vertical (0 = haut, 1 = bas) et taille (1 = normale). */
    public void placer(float centreVertical, float echelle) {
        centreCible = centreVertical;
        tailleCible = echelle;
    }

    /** L'hologramme occupe-t-il ce point (pour savoir si un toucher le vise) ? */
    public boolean touche(float x, float y) {
        float cx = getWidth() / 2f, cy = getHeight() * centre;
        float r = getWidth() * 0.43f * taille;
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) < r * r;
    }

    // ================================================================ shaders
    private static final String ENTETE = "#version 300 es\nprecision highp float;\n";

    private static final String VS_QUAD = ENTETE
            + "in vec2 in_pos; out vec2 v_uv;\n"
            + "void main(){ v_uv = in_pos*0.5+0.5; gl_Position = vec4(in_pos,0.0,1.0); }\n";

    private static final String FS_FOND = ENTETE
            + "uniform vec2 u_res; uniform vec2 u_center; uniform float u_aspect;\n"
            + "uniform float u_R, u_Rh, u_time, u_tv, u_level, u_think, u_onde;\n"
            + "uniform vec3 u_c1, u_c2; uniform float u_spec[48];\n"
            + "out vec4 f_color;\n"
            + "const float PI=3.14159265, TAU=6.2831853;\n"
            + "float hash(vec3 p){ p=fract(p*0.3183099+0.1); p*=17.0; return fract(p.x*p.y*p.z*(p.x+p.y+p.z)); }\n"
            + "float bruit(vec3 x){ vec3 i=floor(x), f=fract(x); f=f*f*(3.0-2.0*f);\n"
            + "  return mix(mix(mix(hash(i),hash(i+vec3(1,0,0)),f.x),mix(hash(i+vec3(0,1,0)),hash(i+vec3(1,1,0)),f.x),f.y),\n"
            + "             mix(mix(hash(i+vec3(0,0,1)),hash(i+vec3(1,0,1)),f.x),mix(hash(i+vec3(0,1,1)),hash(i+vec3(1,1,1)),f.x),f.y),f.z); }\n"
            + "float fbm(vec3 p){ float s=0.0,a=0.5; for(int i=0;i<4;i++){ s+=a*bruit(p); p*=2.03; a*=0.5; } return s; }\n"
            + "float trait(float d, float px, float ep){ return clamp(ep*0.5+0.5-abs(d)/px, 0.0, 1.0); }\n"
            + "void main(){\n"
            + "  vec2 uv = gl_FragCoord.xy/u_res*2.0-1.0; uv.x *= u_aspect; uv -= u_center;\n"
            + "  float px = 2.0/u_res.y;\n"
            + "  float r = length(uv), d = r/u_R, dh = r/u_Rh, a = atan(uv.y, uv.x);\n"
            + "  vec3 col = vec3(0.0); vec3 blanc = vec3(1.0);\n"
            + "  if (d < 0.75) {\n"
            + "    float rc = 0.13 + u_level*0.08 + 0.012*sin(u_time*3.0);\n"
            + "    vec2 q = uv/u_R;\n"
            + "    float t1 = fbm(vec3(q*3.2 + vec2(cos(u_tv*.4), sin(u_tv*.4))*.4, u_time*0.45));\n"
            + "    float t2 = fbm(vec3(q*6.0 - t1*1.5, u_time*0.8 + 4.0));\n"
            + "    col += mix(u_c2, u_c1, t2) * smoothstep(0.62, 0.05, d) * pow(t2, 2.0) * (0.55 + u_level*1.3 + u_think*.4);\n"
            + "    float n = exp(-pow(d/rc, 2.0)*1.2);\n"
            + "    col += mix(u_c1, blanc, n) * n * 1.6;\n"
            + "  }\n"
            + "  col += mix(u_c1, blanc, 0.2) * exp(-d*d*5.0) * (0.22 + u_level*.5);\n"
            + "  col += u_c1 * trait((d-1.0)*u_R, px, 1.4) * 0.25;\n"
            + "  col += u_c2 * smoothstep(1.02, 0.4, d) * 0.035;\n"
            + "  float wr = 0.74 + u_level*0.13*sin(a*7.0+u_time*9.0)*sin(a*3.0-u_time*5.0) + 0.012*sin(a*13.0+u_time*2.0);\n"
            + "  col += mix(u_c1, blanc, .3) * trait((d-wr)*u_R, px, 1.6) * (0.22 + u_level*1.4);\n"
            // spectre de la voix : 96 barres en miroir autour de la sphère
            + "  float fa = fract((a + PI*0.5)/TAU); float m = fa < 0.5 ? fa*2.0 : (1.0-fa)*2.0;\n"
            + "  int bi = int(clamp(m*48.0, 0.0, 47.0));\n"
            + "  float bar = u_spec[bi];\n"
            + "  float centreBarre = abs(fract(fa*96.0)-0.5)*TAU/96.0*r;\n"
            + "  float r0 = 1.24*u_Rh, lg = bar*0.36*u_Rh;\n"
            + "  if (bar > 0.02 && r > r0 && r < r0+lg) col += mix(u_c1, blanc, bar*0.5) * trait(centreBarre, px, 2.2) * (0.5+bar);\n"
            + "  float pointille = step(0.5, fract((a + u_tv*.35)/TAU*64.0));\n"
            + "  col += u_c2 * trait((dh-1.2)*u_Rh, px, 1.3) * pointille * 0.45;\n"
            + "  float bal = mod(a - u_tv*1.3, TAU);\n"
            + "  col += u_c1 * smoothstep(1.05,1.15,dh)*smoothstep(1.86,1.76,dh) * exp(-bal*4.0) * 0.10;\n"
            + "  float g = (a + u_tv*0.12)/TAU*120.0; float idx = floor(g+0.5);\n"
            + "  bool maj = mod(idx, 10.0) < 0.5; float lt = (maj ? 11.0 : 4.5)*px; float rr = 1.88*u_Rh;\n"
            + "  col += u_c2 * step(rr-lt, r)*step(r, rr) * trait(abs(g-idx)*TAU/120.0*r, px, 1.2) * (maj ? 1.0 : 0.6);\n"
            + "  col += u_c2 * trait(r-rr, px, 1.0) * 0.35;\n"
            + "  float loc = mod(a - u_tv*0.23, PI*0.5);\n"
            + "  col += u_c1 * trait(r-1.98*u_Rh, px, 3.2) * step(loc, 0.55+u_level*0.45) * 0.95;\n"
            + "  col += u_c2 * trait(r-2.04*u_Rh, px, 0.9) * 0.28;\n"
            + "  if (u_think > 0.01) {\n"
            + "    col += u_c1 * trait(r-1.74*u_Rh, px, 3.2) * step(mod(a-u_time*3.0, TAU), 1.2) * u_think * 1.2;\n"
            + "    col += u_c2 * trait(r-1.66*u_Rh, px, 1.6) * step(mod(-a-u_time*2.1, TAU), 0.8) * u_think;\n"
            + "  }\n"
            + "  if (u_onde >= 0.0 && u_onde < 1.0) {\n"
            + "    float ro = u_Rh*(0.5 + u_onde*2.6);\n"
            + "    col += mix(u_c1, blanc, .4) * trait(r-ro, px, 3.0 + u_onde*6.0) * (1.0-u_onde)*(1.0-u_onde) * 1.2;\n"
            + "  }\n"
            + "  f_color = vec4(col, 1.0);\n"
            + "}\n";

    private static final String VS_MAILLAGE = ENTETE
            + "in vec3 in_pos; in float in_phase; in float in_t; in float in_rnd;\n"
            + "uniform mat3 u_rot; uniform vec2 u_center; uniform float u_aspect;\n"
            + "uniform float u_R, u_time, u_level, u_think, u_px;\n"
            + "out float v_prof; out float v_t; out float v_rnd;\n"
            + "void main(){\n"
            + "  float w = 1.0 + 0.05*sin(in_phase+u_time*2.0) + u_level*0.13*sin(in_phase*1.6+u_time*9.0) + u_think*0.06*sin(in_pos.y*7.0+u_time*7.0);\n"
            + "  vec3 p = u_rot*(in_pos*w); float f = 3.0/(3.0+p.z);\n"
            + "  vec2 s = u_center + p.xy*u_R*f; gl_Position = vec4(s.x/u_aspect, s.y, 0.0, 1.0);\n"
            + "  v_prof = clamp((p.z+1.3)/2.6, 0.0, 1.0); v_t = in_t; v_rnd = in_rnd;\n"
            + "  gl_PointSize = (1.3 + (1.0-v_prof)*2.2)*u_px;\n"
            + "}\n";

    private static final String FS_TRAITS = ENTETE
            + "in float v_prof; in float v_t; in float v_rnd;\n"
            + "uniform vec3 u_c1, u_c2; uniform float u_time, u_think, u_level;\n"
            + "out vec4 f_color;\n"
            + "void main(){\n"
            + "  vec3 col = mix(u_c1, u_c2, v_prof)*(0.55 - v_prof*0.43);\n"
            + "  float actif = step(v_rnd, 0.16 + 0.45*u_think + u_level*0.4);\n"
            + "  float tete = fract(u_time*(0.35+v_rnd*0.9)*(1.0+u_think*1.5) + v_rnd*17.0)*1.4 - 0.2;\n"
            + "  float e = tete - v_t; float tr = (e > 0.0 && e < 0.3) ? 1.0 - e/0.3 : 0.0;\n"
            + "  col += vec3(1.0)*tr*tr*actif*1.8*(1.0 - v_prof*.5);\n"
            + "  f_color = vec4(col, 1.0);\n"
            + "}\n";

    private static final String FS_SOMMETS = ENTETE
            + "in float v_prof; in float v_t; in float v_rnd;\n"
            + "uniform vec3 u_c1; out vec4 f_color;\n"
            + "void main(){ float r = length(gl_PointCoord-0.5)*2.0; float a = exp(-r*r*3.5)*step(r,1.0);\n"
            + "  f_color = vec4(mix(u_c1, vec3(1.0), 0.45*(1.0-v_prof))*(0.8-v_prof*0.48)*a, 1.0); }\n";

    private static final String VS_PARTICULES = ENTETE
            + "in float in_r; in float in_a; in float in_v; in float in_ix; in float in_iz; in float in_taille;\n"
            + "uniform vec2 u_center; uniform float u_aspect; uniform float u_R, u_tv, u_level, u_px, u_fantomes; uniform vec3 u_c1;\n"
            + "out vec3 v_col; out float v_a;\n"
            + "mat3 rx(float a){ float c=cos(a), s=sin(a); return mat3(1,0,0, 0,c,s, 0,-s,c); }\n"
            + "mat3 ry(float a){ float c=cos(a), s=sin(a); return mat3(c,0,-s, 0,1,0, s,0,c); }\n"
            + "mat3 rz(float a){ float c=cos(a), s=sin(a); return mat3(c,s,0, -s,c,0, 0,0,1); }\n"
            + "void main(){\n"
            + "  float k = float(gl_InstanceID);\n"
            + "  float ang = in_a + u_tv*in_v - k*0.05*sign(in_v);\n"
            + "  float r = in_r*(in_r < 1.0 ? (1.0+u_level*0.5) : (1.0+u_level*0.08));\n"
            + "  vec3 p = rz(in_iz)*ry(u_tv*0.15)*rx(in_ix+0.4)*vec3(cos(ang)*r, 0.0, sin(ang)*r);\n"
            + "  float f = 3.0/(3.0+p.z); vec2 s = u_center + p.xy*u_R*f; gl_Position = vec4(s.x/u_aspect, s.y, 0.0, 1.0);\n"
            + "  float prof = clamp((p.z+1.0)/2.0, 0.0, 1.0); float fant = 1.0 - k/u_fantomes;\n"
            + "  gl_PointSize = in_taille*u_px*(0.55+0.45*fant)*(1.25-prof*0.5);\n"
            + "  v_col = mix(vec3(1.0), u_c1, min(1.0, in_r*1.6));\n"
            + "  v_a = pow(fant, 1.6)*(in_r < 1.0 ? 0.75 : 0.32)*(1.15-prof*0.6);\n"
            + "}\n";

    private static final String FS_PARTICULES = ENTETE
            + "in vec3 v_col; in float v_a; out vec4 f_color;\n"
            + "void main(){ float r = length(gl_PointCoord-0.5)*2.0; f_color = vec4(v_col*exp(-r*r*4.0)*step(r,1.0)*v_a, 1.0); }\n";

    private static final String VS_ANNEAU = ENTETE
            + "in float in_ang; uniform mat3 u_mat; uniform vec2 u_center; uniform float u_aspect; uniform float u_R, u_rayon, u_rot0;\n"
            + "out float v_ang; out float v_prof;\n"
            + "void main(){ float a = in_ang + u_rot0; float rr = u_rayon*(1.0 + (float(gl_InstanceID)-1.0)*0.0045);\n"
            + "  vec3 p = u_mat*vec3(cos(a)*rr, 0.0, sin(a)*rr); float f = 3.0/(3.0+p.z);\n"
            + "  vec2 s = u_center + p.xy*u_R*f; gl_Position = vec4(s.x/u_aspect, s.y, 0.0, 1.0);\n"
            + "  v_ang = in_ang; v_prof = 1.0 - clamp((p.z+1.6)/3.2, 0.0, 1.0); }\n";

    private static final String FS_ANNEAU = ENTETE
            + "in float v_ang; in float v_prof; uniform vec3 u_c1, u_c2; uniform float u_segs; out vec4 f_color;\n"
            + "void main(){ float vis = 1.0; if (u_segs > 0.5) { float s = fract(v_ang/6.2831853*u_segs); vis = smoothstep(0.74, 0.70, s); }\n"
            + "  f_color = vec4(mix(u_c2, u_c1, v_prof)*(0.4+0.55*v_prof)*vis, 1.0); }\n";

    private static final String VS_POINT = ENTETE
            + "in vec2 in_pos; in vec3 in_col; in float in_taille; uniform float u_px; out vec3 v_col;\n"
            + "void main(){ gl_Position = vec4(in_pos, 0.0, 1.0); v_col = in_col; gl_PointSize = in_taille*u_px; }\n";

    private static final String FS_POINT = ENTETE
            + "in vec3 v_col; out vec4 f_color;\n"
            + "void main(){ float r = length(gl_PointCoord-0.5)*2.0; float a = smoothstep(1.0,0.55,r) + smoothstep(1.0,0.0,r)*0.6;\n"
            + "  f_color = vec4(v_col*a, 1.0); }\n";

    private static final String FS_REDUIRE = ENTETE
            + "in vec2 v_uv; uniform sampler2D u_tex; uniform vec2 u_texel; out vec4 f_color;\n"
            + "void main(){ vec3 c = texture(u_tex, v_uv+u_texel*vec2(-1,-1)).rgb + texture(u_tex, v_uv+u_texel*vec2(1,-1)).rgb\n"
            + "  + texture(u_tex, v_uv+u_texel*vec2(-1,1)).rgb + texture(u_tex, v_uv+u_texel*vec2(1,1)).rgb; f_color = vec4(c*0.25, 1.0); }\n";

    private static final String FS_FLOU = ENTETE
            + "in vec2 v_uv; uniform sampler2D u_tex; uniform vec2 u_dir; out vec4 f_color;\n"
            + "void main(){ vec3 c = texture(u_tex, v_uv).rgb*0.227027;\n"
            + "  c += (texture(u_tex, v_uv+u_dir*1.3846154).rgb + texture(u_tex, v_uv-u_dir*1.3846154).rgb)*0.3162162;\n"
            + "  c += (texture(u_tex, v_uv+u_dir*3.2307692).rgb + texture(u_tex, v_uv-u_dir*3.2307692).rgb)*0.0702703;\n"
            + "  f_color = vec4(c, 1.0); }\n";

    private static final String FS_FINAL = ENTETE
            + "in vec2 v_uv; uniform sampler2D u_scene, u_b1, u_b2, u_b3;\n"
            + "uniform float u_time, u_glitch, u_aspect; uniform vec2 u_center; uniform vec3 u_c1; out vec4 f_color;\n"
            + "float h(float n){ return fract(sin(n)*43758.5453); }\n"
            + "void main(){\n"
            + "  vec2 uv = v_uv;\n"
            + "  if (u_glitch > 0.0) { float bande = floor(uv.y*38.0); float on = step(0.72, h(bande + floor(u_time*24.0)));\n"
            + "    uv.x += (h(bande*7.1 + u_time) - 0.5)*0.05*u_glitch*on; }\n"
            + "  vec3 c = texture(u_scene, uv).rgb + texture(u_b1, uv).rgb*0.55 + texture(u_b2, uv).rgb*0.75 + texture(u_b3, uv).rgb*0.95;\n"
            + "  if (u_glitch > 0.0) c.r += texture(u_scene, uv + vec2(0.006*u_glitch, 0.0)).r*0.6*u_glitch;\n"
            + "  c = 1.0 - exp(-c*1.15);\n"
            // fond : dégradé nocturne avec un halo léger derrière l'hologramme et une grille discrète
            + "  vec2 p = v_uv*2.0-1.0; p.x *= u_aspect; float dc = length(p - u_center);\n"
            + "  vec3 fond = mix(vec3(0.008,0.016,0.035), vec3(0.02,0.05,0.09), exp(-dc*dc*1.2));\n"
            + "  fond += u_c1*0.025*exp(-dc*dc*3.0);\n"
            + "  vec2 gr = abs(fract(p*9.0)-0.5); float grille = smoothstep(0.485, 0.5, max(gr.x, gr.y));\n"
            + "  fond += vec3(0.05,0.12,0.18)*grille*0.18*smoothstep(1.6, 0.2, dc);\n"
            + "  fond *= 1.0 - 0.35*smoothstep(0.6, 1.6, length(v_uv*2.0-1.0));\n"
            + "  c = fond + c*(1.0-fond);\n"
            + "  c *= 0.965 + 0.035*sin(gl_FragCoord.y*1.4 + u_time*14.0);\n"
            + "  f_color = vec4(c, 1.0);\n"
            + "}\n";

    // ================================================================ objets OpenGL
    private int pFond, pTraits, pSommets, pPart, pAnneau, pPoint, pReduire, pFlou, pFinal;
    private int vboQuad, vboSommets, vboTraits, vboPart, vboAnneau, vboPoints;
    private int nSommets, nTraits, nPart;
    private static final int FANTOMES = 5;
    private float[] sommets, phases;
    private final HashMap<String, Integer> uniformes = new HashMap<>();
    private int W = 1, H = 1, FW = 1, FH = 1;
    private int fboScene, texScene;
    private final int[][] niveaux = new int[3][];   // {w, h, texA, fboA, texB, fboB}
    private boolean flottant = true;
    private final FloatBuffer tampon = ByteBuffer.allocateDirect(64 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final float[][] anneaux = {{1.32f, 1.2f, .35f, .45f, 3}, {1.45f, -.9f, -.7f, -.32f, 5}, {1.6f, .25f, 1.2f, .22f, 0}};

    private static int compiler(int type, String src) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("shader : " + GLES30.glGetShaderInfoLog(s));
        return s;
    }

    private static int programme(String vs, String fs) {
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, compiler(GLES30.GL_VERTEX_SHADER, vs));
        GLES30.glAttachShader(p, compiler(GLES30.GL_FRAGMENT_SHADER, fs));
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("programme : " + GLES30.glGetProgramInfoLog(p));
        return p;
    }

    private static int tampon(float[] donnees) {
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, b[0]);
        FloatBuffer fb = ByteBuffer.allocateDirect(donnees.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        fb.put(donnees).position(0);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, donnees.length * 4, fb, GLES30.GL_STATIC_DRAW);
        return b[0];
    }

    private int u(int p, String nom) {
        String cle = p + ":" + nom;
        Integer l = uniformes.get(cle);
        if (l == null) {
            l = GLES30.glGetUniformLocation(p, nom);
            uniformes.put(cle, l);
        }
        return l;
    }

    /** Branche les attributs d'un tampon ; ceux que le pilote a retirés du shader sont simplement sautés. */
    private static void attributs(int p, int vbo, String[] noms, int[] tailles) {
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        int pas = 0;
        for (int t : tailles) pas += t * 4;
        int decalage = 0;
        for (int i = 0; i < noms.length; i++) {
            int l = GLES30.glGetAttribLocation(p, noms[i]);
            if (l >= 0) {
                GLES30.glEnableVertexAttribArray(l);
                GLES30.glVertexAttribPointer(l, tailles[i], GLES30.GL_FLOAT, false, pas, decalage);
            }
            decalage += tailles[i] * 4;
        }
    }

    private static void detacher(int p, String[] noms) {
        for (String n : noms) {
            int l = GLES30.glGetAttribLocation(p, n);
            if (l >= 0) GLES30.glDisableVertexAttribArray(l);
        }
    }

    // ================================================================ géométrie
    private void icosphere(int niveaux, ArrayList<float[]> v, ArrayList<int[]> aretes) {
        float t = (float) ((1 + Math.sqrt(5)) / 2);
        float[][] base = {{-1, t, 0}, {1, t, 0}, {-1, -t, 0}, {1, -t, 0}, {0, -1, t}, {0, 1, t}, {0, -1, -t}, {0, 1, -t},
                {t, 0, -1}, {t, 0, 1}, {-t, 0, -1}, {-t, 0, 1}};
        for (float[] p : base) v.add(norm(p));
        int[][] f = {{0, 11, 5}, {0, 5, 1}, {0, 1, 7}, {0, 7, 10}, {0, 10, 11}, {1, 5, 9}, {5, 11, 4}, {11, 10, 2}, {10, 7, 6},
                {7, 1, 8}, {3, 9, 4}, {3, 4, 2}, {3, 2, 6}, {3, 6, 8}, {3, 8, 9}, {4, 9, 5}, {2, 4, 11}, {6, 2, 10}, {8, 6, 7}, {9, 8, 1}};
        ArrayList<int[]> faces = new ArrayList<>();
        for (int[] x : f) faces.add(x);
        for (int n = 0; n < niveaux; n++) {
            HashMap<Long, Integer> cache = new HashMap<>();
            ArrayList<int[]> nf = new ArrayList<>();
            for (int[] x : faces) {
                int ab = milieu(x[0], x[1], v, cache), bc = milieu(x[1], x[2], v, cache), ca = milieu(x[2], x[0], v, cache);
                nf.add(new int[]{x[0], ab, ca});
                nf.add(new int[]{x[1], bc, ab});
                nf.add(new int[]{x[2], ca, bc});
                nf.add(new int[]{ab, bc, ca});
            }
            faces = nf;
        }
        HashSet<Long> vues = new HashSet<>();
        for (int[] x : faces) {
            for (int k = 0; k < 3; k++) {
                int a = x[k], b = x[(k + 1) % 3];
                long cle = (long) Math.min(a, b) * 100000L + Math.max(a, b);
                if (vues.add(cle)) aretes.add(new int[]{Math.min(a, b), Math.max(a, b)});
            }
        }
    }

    private static float[] norm(float[] p) {
        float l = (float) Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        return new float[]{p[0] / l, p[1] / l, p[2] / l};
    }

    private static int milieu(int a, int b, ArrayList<float[]> v, HashMap<Long, Integer> cache) {
        long cle = (long) Math.min(a, b) * 100000L + Math.max(a, b);
        Integer i = cache.get(cle);
        if (i != null) return i;
        float[] p = v.get(a), q = v.get(b);
        v.add(norm(new float[]{(p[0] + q[0]) / 2, (p[1] + q[1]) / 2, (p[2] + q[2]) / 2}));
        cache.put(cle, v.size() - 1);
        return v.size() - 1;
    }

    /** Matrice de rotation 3x3 (Rz·Ry·Rx), rangée par lignes. */
    private static float[] matrice(float ax, float ay, float az) {
        float cx = (float) Math.cos(ax), sx = (float) Math.sin(ax), cy = (float) Math.cos(ay), sy = (float) Math.sin(ay);
        float cz = (float) Math.cos(az), sz = (float) Math.sin(az);
        float[] rx = {1, 0, 0, 0, cx, -sx, 0, sx, cx}, ry = {cy, 0, sy, 0, 1, 0, -sy, 0, cy}, rz = {cz, -sz, 0, sz, cz, 0, 0, 0, 1};
        return mul(rz, mul(ry, rx));
    }

    private static float[] mul(float[] a, float[] b) {
        float[] r = new float[9];
        for (int i = 0; i < 3; i++)
            for (int j = 0; j < 3; j++)
                r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
        return r;
    }

    private static float[] colonnes(float[] m) {   // OpenGL lit les matrices par colonnes
        return new float[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]};
    }

    // ================================================================ cycle OpenGL
    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        uniformes.clear();
        pFond = programme(VS_QUAD, FS_FOND);
        pTraits = programme(VS_MAILLAGE, FS_TRAITS);
        pSommets = programme(VS_MAILLAGE, FS_SOMMETS);
        pPart = programme(VS_PARTICULES, FS_PARTICULES);
        pAnneau = programme(VS_ANNEAU, FS_ANNEAU);
        pPoint = programme(VS_POINT, FS_POINT);
        pReduire = programme(VS_QUAD, FS_REDUIRE);
        pFlou = programme(VS_QUAD, FS_FLOU);
        pFinal = programme(VS_QUAD, FS_FINAL);
        vboQuad = tampon(new float[]{-1, -1, 1, -1, -1, 1, 1, 1});

        ArrayList<float[]> v = new ArrayList<>();
        ArrayList<int[]> ar = new ArrayList<>();
        icosphere(3, v, ar);
        Random rng = new Random(7);
        nSommets = v.size();
        sommets = new float[nSommets * 3];
        phases = new float[nSommets];
        float[] s = new float[nSommets * 6];
        for (int i = 0; i < nSommets; i++) {
            float[] p = v.get(i);
            float ph = (float) (2.2 * (Math.sin(2.1 * p[0] + 0.5) + Math.sin(2.7 * p[1] + 1.3) + Math.sin(1.9 * p[2] + 2.1)));
            phases[i] = ph;
            System.arraycopy(p, 0, sommets, i * 3, 3);
            s[i * 6] = p[0]; s[i * 6 + 1] = p[1]; s[i * 6 + 2] = p[2]; s[i * 6 + 3] = ph; s[i * 6 + 4] = 0; s[i * 6 + 5] = 1;
        }
        vboSommets = tampon(s);
        nTraits = ar.size() * 2;
        float[] l = new float[nTraits * 6];
        for (int e = 0; e < ar.size(); e++) {
            float rnd = rng.nextFloat();
            for (int k = 0; k < 2; k++) {
                int i = ar.get(e)[k], o = (e * 2 + k) * 6;
                l[o] = sommets[i * 3]; l[o + 1] = sommets[i * 3 + 1]; l[o + 2] = sommets[i * 3 + 2];
                l[o + 3] = phases[i]; l[o + 4] = k; l[o + 5] = rnd;
            }
        }
        vboTraits = tampon(l);

        int n1 = 1500, n2 = 500;
        nPart = n1 + n2;
        float[] pa = new float[nPart * 6];
        for (int i = 0; i < nPart; i++) {
            boolean noyau = i < n1;
            float r = noyau ? (float) (Math.pow(0.1 + rng.nextFloat() * 0.45, 1.2) * 1.25) : 1.05f + rng.nextFloat() * 0.95f;
            float vit = (noyau ? 0.4f + rng.nextFloat() * 1.4f : 0.04f + rng.nextFloat() * 0.14f) * (rng.nextBoolean() ? 1 : -1);
            int o = i * 6;
            pa[o] = r; pa[o + 1] = rng.nextFloat() * 6.283f; pa[o + 2] = vit;
            pa[o + 3] = rng.nextFloat() * 3.14f; pa[o + 4] = rng.nextFloat() * 3.14f;
            pa[o + 5] = noyau ? 1.6f + rng.nextFloat() * 1.6f : 1.0f + rng.nextFloat() * 1.2f;
        }
        vboPart = tampon(pa);
        float[] ang = new float[361];
        for (int i = 0; i < 361; i++) ang[i] = (float) (i * Math.PI * 2 / 360);
        vboAnneau = tampon(ang);
        int[] b = new int[1];
        GLES30.glGenBuffers(1, b, 0);
        vboPoints = b[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboPoints);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 64 * 4, null, GLES30.GL_DYNAMIC_DRAW);
        W = H = 0;
    }

    private int[] cible(int w, int h) {
        int[] t = new int[1], f = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        if (flottant) GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, w, h, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null);
        else GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glGenFramebuffers(1, f, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, t[0], 0);
        if (flottant && GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            flottant = false;   // la puce n'accepte pas les couleurs « HDR » : on passe en 8 bits
            GLES30.glDeleteFramebuffers(1, f, 0);
            GLES30.glDeleteTextures(1, t, 0);
            return cible(w, h);
        }
        return new int[]{t[0], f[0]};
    }

    private void liberer() {
        if (texScene != 0) {
            GLES30.glDeleteTextures(1, new int[]{texScene}, 0);
            GLES30.glDeleteFramebuffers(1, new int[]{fboScene}, 0);
            texScene = 0;
        }
        for (int i = 0; i < 3; i++) {
            if (niveaux[i] != null) {
                GLES30.glDeleteTextures(2, new int[]{niveaux[i][2], niveaux[i][4]}, 0);
                GLES30.glDeleteFramebuffers(2, new int[]{niveaux[i][3], niveaux[i][5]}, 0);
                niveaux[i] = null;
            }
        }
    }

    private void preparerTampons() {
        liberer();
        FW = Math.max(16, Math.round(W * echelleRendu));
        FH = Math.max(16, Math.round(H * echelleRendu));
        int[] s = cible(FW, FH);
        texScene = s[0];
        fboScene = s[1];
        for (int i = 0; i < 3; i++) {
            int d = 2 << i, w = Math.max(8, FW / d), h = Math.max(8, FH / d);
            int[] a = cible(w, h), b = cible(w, h);
            niveaux[i] = new int[]{w, h, a[0], a[1], b[0], b[1]};
        }
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int w, int h) {
        W = w;
        H = h;
        preparerTampons();
    }

    private void quad(int p) {
        String[] n = {"in_pos"};
        attributs(p, vboQuad, n, new int[]{2});
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        detacher(p, n);
    }

    private void communs(int p, float t, float R, float Rh, float cy, float niveau) {
        float aspect = (float) FW / FH;
        GLES30.glUseProgram(p);
        GLES30.glUniform2f(u(p, "u_res"), FW, FH);
        GLES30.glUniform2f(u(p, "u_center"), incX * 0.03f, cy);
        GLES30.glUniform1f(u(p, "u_aspect"), aspect);
        GLES30.glUniform1f(u(p, "u_R"), R);
        GLES30.glUniform1f(u(p, "u_Rh"), Rh);
        GLES30.glUniform1f(u(p, "u_time"), t);
        GLES30.glUniform1f(u(p, "u_tv"), tv);
        GLES30.glUniform1f(u(p, "u_level"), niveau);
        GLES30.glUniform1f(u(p, "u_think"), pense);
        GLES30.glUniform1f(u(p, "u_px"), FH / 1250f);
        GLES30.glUniform3f(u(p, "u_c1"), c1[0], c1[1], c1[2]);
        GLES30.glUniform3f(u(p, "u_c2"), c2[0], c2[1], c2[2]);
    }

    private float[][] palette(Etat e) {
        switch (e) {
            case ECOUTE: return new float[][]{{0.24f, 0.96f, 0.86f}, {0.2f, 0.55f, 1f}};
            case PAROLE: return new float[][]{{0.43f, 0.96f, 1f}, {0.67f, 0.43f, 1f}};
            case REFLEXION: return new float[][]{{1f, 0.75f, 0.27f}, {1f, 0.43f, 0.24f}};
            case ERREUR: return new float[][]{{1f, 0.35f, 0.31f}, {1f, 0.24f, 0.59f}};
            default: return new float[][]{{0.16f, 0.72f, 0.9f}, {0.4f, 0.45f, 1f}};
        }
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long maintenant = System.nanoTime();
        float dt = Math.min(0.05f, (maintenant - dernier) / 1e9f);
        dernier = maintenant;
        float t = (maintenant - debut) / 1e9f;
        Etat e = etat;

        // --- états qui évoluent en douceur
        float[][] pal = palette(e);
        for (int i = 0; i < 3; i++) {
            c1[i] += (pal[0][i] - c1[i]) * Math.min(1f, dt * 4f);
            c2[i] += (pal[1][i] - c2[i]) * Math.min(1f, dt * 4f);
        }
        pense += ((e == Etat.REFLEXION || e == Etat.DEMARRAGE ? 1f : 0f) - pense) * Math.min(1f, dt * 3f);
        float energie = 0f;
        synchronized (spectreCible) {
            for (int i = 0; i < 48; i++) {
                spectre[i] += (spectreCible[i] - spectre[i]) * Math.min(1f, dt * 18f);
                spectreCible[i] *= 0.92f;
                energie += spectre[i];
            }
        }
        energie /= 48f;
        float cibleVol = e == Etat.ECOUTE ? volumeCible : e == Etat.PAROLE ? Math.min(1f, energie * 2.2f) : 0f;
        volume += (cibleVol - volume) * Math.min(1f, dt * 10f);
        if (e != Etat.ECOUTE) volumeCible *= 0.9f;
        if (e == Etat.ECOUTE) {   // ta voix fait aussi vibrer le spectre
            for (int i = 0; i < 48; i++) {
                float n = (float) (0.5 + 0.5 * Math.sin(i * 0.9 + t * 11) * Math.sin(i * 0.37 - t * 7));
                spectre[i] = Math.max(spectre[i], volume * n * 0.9f);
            }
        }
        incX += (cibleX - incX) * Math.min(1f, dt * 4f);
        incY += (cibleY - incY) * Math.min(1f, dt * 4f);
        centre += (centreCible - centre) * Math.min(1f, dt * 5f);
        taille += (tailleCible - taille) * Math.min(1f, dt * 5f);
        tv += dt * (1f + 1.4f * pense);

        float aspect = (float) FW / FH;
        float apparition = Math.min(1f, t / 1.2f);
        float rebond = (float) (apparition * (1 + 0.12 * Math.sin(apparition * Math.PI)));
        float Rh = 0.45f * Math.min(aspect, 1f) * taille * rebond;
        float R = Rh * (1 + volume * 0.1f) * 1.03f;
        float cy = 1f - 2f * centre + (float) Math.sin(t * 1.05) * 0.01f;
        float[] M = matrice(0.4f + (float) Math.sin(t * 0.27) * 0.2f - incY * 0.5f, tv * 0.3f + incX * 0.6f,
                (float) Math.sin(t * 0.19) * 0.15f);

        // --- la scène, en lumière additionnée
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboScene);
        GLES30.glViewport(0, 0, FW, FH);
        GLES30.glClearColor(0, 0, 0, 1);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE);

        communs(pFond, t, R, Rh, cy, volume);
        GLES30.glUniform1fv(u(pFond, "u_spec"), 48, spectre, 0);
        float ondeT = ondeDepuis == 0 ? -1f : (maintenant - ondeDepuis) / 1e9f / 0.9f;
        GLES30.glUniform1f(u(pFond, "u_onde"), ondeT);
        quad(pFond);

        String[] nm = {"in_pos", "in_phase", "in_t", "in_rnd"};
        int[] tm = {3, 1, 1, 1};
        float[] Mc = colonnes(M);
        communs(pTraits, t, R, Rh, cy, volume);
        GLES30.glUniformMatrix3fv(u(pTraits, "u_rot"), 1, false, Mc, 0);
        attributs(pTraits, vboTraits, nm, tm);
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, nTraits);
        detacher(pTraits, nm);
        communs(pSommets, t, R, Rh, cy, volume);
        GLES30.glUniformMatrix3fv(u(pSommets, "u_rot"), 1, false, Mc, 0);
        attributs(pSommets, vboSommets, nm, tm);
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, nSommets);
        detacher(pSommets, nm);

        String[] np = {"in_r", "in_a", "in_v", "in_ix", "in_iz", "in_taille"};
        communs(pPart, t, R, Rh, cy, volume);
        GLES30.glUniform1f(u(pPart, "u_fantomes"), FANTOMES);
        attributs(pPart, vboPart, np, new int[]{1, 1, 1, 1, 1, 1});
        GLES30.glDrawArraysInstanced(GLES30.GL_POINTS, 0, nPart, FANTOMES);
        detacher(pPart, np);

        String[] na = {"in_ang"};
        communs(pAnneau, t, R, Rh, cy, volume);
        attributs(pAnneau, vboAnneau, na, new int[]{1});
        tampon.clear();
        int nPts = 0;
        for (float[] a : anneaux) {
            float r0 = tv * a[3];
            float[] Ma = matrice(a[1], t * 0.08f, a[2]);
            GLES30.glUniformMatrix3fv(u(pAnneau, "u_mat"), 1, false, colonnes(Ma), 0);
            GLES30.glUniform1f(u(pAnneau, "u_rayon"), a[0]);
            GLES30.glUniform1f(u(pAnneau, "u_rot0"), r0);
            GLES30.glUniform1f(u(pAnneau, "u_segs"), a[4]);
            GLES30.glDrawArraysInstanced(GLES30.GL_LINE_STRIP, 0, 361, 3);
            // satellite qui file sur l'anneau
            float sa = r0 * 1.8f;
            float qx = (float) Math.cos(sa) * a[0], qz = (float) Math.sin(sa) * a[0];
            float px = Ma[0] * qx + Ma[2] * qz, py = Ma[3] * qx + Ma[5] * qz, pz = Ma[6] * qx + Ma[8] * qz;
            float f = 3f / (3f + pz);
            float sx = (incX * 0.03f + px * R * f) / aspect, sy = cy + py * R * f;
            tampon.put(new float[]{sx, sy, 1, 1, 1, 7f, sx, sy, c1[0] * .6f, c1[1] * .6f, c1[2] * .6f, 18f});
            nPts += 2;
        }
        detacher(pAnneau, na);
        tampon.position(0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboPoints);
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, nPts * 6 * 4, tampon);
        GLES30.glUseProgram(pPoint);
        GLES30.glUniform1f(u(pPoint, "u_px"), FH / 1250f);
        String[] nq = {"in_pos", "in_col", "in_taille"};
        attributs(pPoint, vboPoints, nq, new int[]{2, 3, 1});
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, nPts);
        detacher(pPoint, nq);

        // --- lueur (bloom) sur 3 niveaux
        GLES30.glDisable(GLES30.GL_BLEND);
        int source = texScene, ws = FW, hs = FH;
        for (int i = 0; i < 3; i++) {
            int[] nv = niveaux[i];
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, nv[3]);
            GLES30.glViewport(0, 0, nv[0], nv[1]);
            GLES30.glUseProgram(pReduire);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, source);
            GLES30.glUniform1i(u(pReduire, "u_tex"), 0);
            GLES30.glUniform2f(u(pReduire, "u_texel"), 0.5f / ws, 0.5f / hs);
            quad(pReduire);
            GLES30.glUseProgram(pFlou);
            GLES30.glUniform1i(u(pFlou, "u_tex"), 0);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, nv[5]);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nv[2]);
            GLES30.glUniform2f(u(pFlou, "u_dir"), 1f / nv[0], 0f);
            quad(pFlou);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, nv[3]);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nv[4]);
            GLES30.glUniform2f(u(pFlou, "u_dir"), 0f, 1f / nv[1]);
            quad(pFlou);
            source = nv[2];
            ws = nv[0];
            hs = nv[1];
        }

        // --- image finale à l'écran (avec le fond)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, W, H);
        GLES30.glUseProgram(pFinal);
        int[] tex = {texScene, niveaux[0][2], niveaux[1][2], niveaux[2][2]};
        String[] noms = {"u_scene", "u_b1", "u_b2", "u_b3"};
        for (int i = 0; i < 4; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[i]);
            GLES30.glUniform1i(u(pFinal, noms[i]), i);
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        float glitch = glitchDepuis == 0 ? 0f : Math.max(0f, 1f - (maintenant - glitchDepuis) / 1e9f / 0.35f);
        GLES30.glUniform1f(u(pFinal, "u_time"), t);
        GLES30.glUniform1f(u(pFinal, "u_glitch"), glitch);
        GLES30.glUniform1f(u(pFinal, "u_aspect"), (float) W / H);
        GLES30.glUniform2f(u(pFinal, "u_center"), 0f, cy);
        GLES30.glUniform3f(u(pFinal, "u_c1"), c1[0], c1[1], c1[2]);
        quad(pFinal);

        // --- qualité adaptative : si le téléphone peine, on calcule l'image un peu plus petite
        float duree = (System.nanoTime() - maintenant) / 1e9f;
        moyenneImage = moyenneImage * 0.95f + Math.max(duree, dt) * 0.05f;
        if (t > 3f && moyenneImage > 0.024f && echelleRendu > 0.5f) {
            echelleRendu -= 0.1f;
            moyenneImage = 0.016f;
            preparerTampons();
        }
    }
}
