#!/usr/bin/env bash
# Installe le serveur de Jarvis sur une machine Ubuntu (Oracle Cloud gratuit, Raspberry Pi…).
# Usage : curl -fsSL https://raw.githubusercontent.com/lalelulo-beep/jarvis-android/main/serveur/installer.sh | bash -s -- CODE
set -e
CODE="$1"
if [ -z "$CODE" ]; then echo "Il manque le code secret (donné par « Connecter Jarvis au serveur » sur ton PC)."; exit 1; fi
DOSSIER="$HOME/jarvis"
echo "==> 1/5 Paquets du système"
sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq python3-venv python3-pip ffmpeg curl iptables-persistent >/dev/null
sudo timedatectl set-timezone Europe/Paris || true
# Petite machine (1 Go) : on ajoute 2 Go de mémoire d'appoint sur le disque
RAM_MO=$(free -m | awk '/^Mem:/{print $2}')
if [ "$RAM_MO" -lt 3000 ] && [ ! -f /swapfile ]; then
  sudo fallocate -l 2G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile >/dev/null && sudo swapon /swapfile
  echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab >/dev/null
fi
echo "==> 2/5 Dossier et lanceur de Jarvis"
mkdir -p "$DOSSIER"
cd "$DOSSIER"
printf 'Code secret de Jarvis :\n%s\n' "$CODE" > telephone_code.txt
chmod 600 telephone_code.txt
curl -fsSL https://raw.githubusercontent.com/lalelulo-beep/jarvis-android/main/serveur/lanceur_serveur.py -o lanceur_serveur.py
echo "==> 3/5 Python (cerveau en ligne, voix, reconnaissance vocale)"
python3 -m venv .venv
.venv/bin/pip install -q --upgrade pip
.venv/bin/pip install -q anthropic ollama edge-tts faster-whisper numpy psutil
echo "==> 4/5 Ollama (mémoire par le sens)"
if [ "$RAM_MO" -ge 3000 ]; then
  curl -fsSL https://ollama.com/install.sh | sh >/dev/null 2>&1 || echo "(Ollama non installé : la mémoire marchera par mots-clés)"
else
  echo "(petite machine : pas d'Ollama, la mémoire marchera par mots-clés)"
fi
sudo tee /etc/systemd/system/jarvis.service >/dev/null <<SERVICE
[Unit]
Description=Jarvis (cerveau)
After=network-online.target
Wants=network-online.target

[Service]
User=$USER
WorkingDirectory=$DOSSIER
ExecStart=$DOSSIER/.venv/bin/python -u $DOSSIER/lanceur_serveur.py
Restart=always
RestartSec=3
Environment=PYTHONUNBUFFERED=1

[Install]
WantedBy=multi-user.target
SERVICE
sudo systemctl daemon-reload
sudo systemctl enable --now jarvis
echo "==> 5/5 Tailscale (réseau privé entre ton PC, ton téléphone et ce serveur)"
curl -fsSL https://tailscale.com/install.sh | sh >/dev/null
# Le pare-feu d'Oracle bloque tout par défaut : on n'ouvre QUE le réseau privé Tailscale
sudo iptables -I INPUT -i tailscale0 -j ACCEPT
sudo netfilter-persistent save >/dev/null 2>&1 || true
echo
echo "Ouvre le lien qui va s'afficher pour relier ce serveur à TON compte Tailscale :"
sudo tailscale up
IP=$(tailscale ip -4 | head -n1)
echo
echo "=============================================================="
echo " Serveur prêt ! Adresse à donner à Jarvis sur ton PC : $IP"
echo "=============================================================="
