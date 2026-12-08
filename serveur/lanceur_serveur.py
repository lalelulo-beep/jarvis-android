"""Lanceur du serveur Jarvis.

Si le cerveau de Jarvis est déjà là (serveur_jarvis.py), on le démarre.
Sinon, on attend que le PC d'Alexis envoie le code et les données (protégé par le code secret).
"""
import base64
import hmac
import json
import os
import runpy
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

DOSSIER = Path(__file__).resolve().parent
os.chdir(DOSSIER)
sys.path.insert(0, str(DOSSIER))
EXTENSIONS = {".py", ".json", ".jsonl", ".txt", ".db", ".md"}

if (DOSSIER / "serveur_jarvis.py").exists() and os.environ.get("JARVIS_ATTENTE") != "1":
    runpy.run_path(str(DOSSIER / "serveur_jarvis.py"), run_name="__main__")
    sys.exit(0)

CODE = (DOSSIER / "telephone_code.txt").read_text(encoding="utf-8").strip().splitlines()[-1].strip()


class Reception(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _json(self, statut, donnees):
        corps = json.dumps(donnees).encode()
        self.send_response(statut)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(corps)))
        self.end_headers()
        self.wfile.write(corps)

    def _ok(self):
        donne = (self.headers.get("Authorization") or "").replace("Bearer ", "").strip()
        if hmac.compare_digest(donne, CODE):
            return True
        self._json(401, {"erreur": "code incorrect"})
        return False

    def do_GET(self):
        if not self._ok():
            return
        if self.path == "/ping":
            return self._json(200, {"ok": True, "nom": "Jarvis (en attente du PC)"})
        if self.path == "/admin/empreintes":
            return self._json(200, {"empreintes": {}, "donnees": (DOSSIER / "memoire.json").exists()})
        self._json(404, {"erreur": "en attente du code de Jarvis"})

    def do_POST(self):
        if not self._ok():
            return
        n = int(self.headers.get("Content-Length") or 0)
        d = json.loads(self.rfile.read(n) or b"{}")
        if self.path == "/admin/fichiers":
            ecrits = []
            for nom, contenu in (d.get("fichiers") or {}).items():
                nom = Path(nom).name
                if Path(nom).suffix in EXTENSIONS:
                    (DOSSIER / nom).write_bytes(base64.b64decode(contenu))
                    ecrits.append(nom)
            return self._json(200, {"ecrits": ecrits})
        if self.path == "/admin/redemarrer":
            self._json(200, {"ok": True})
            os._exit(3)
        self._json(404, {"erreur": "introuvable"})


print("Serveur Jarvis : en attente du PC (code et données)…", flush=True)
ThreadingHTTPServer(("0.0.0.0", int(os.environ.get("JARVIS_PORT", "8766"))), Reception).serve_forever()
