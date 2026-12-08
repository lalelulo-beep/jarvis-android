# Jarvis pour Android

C'est l'assistant vocal du téléphone, relié à Jarvis sur le PC. Il peut remplacer Gemini ou Bixby.
L'APK est compilé automatiquement par GitHub Actions et publié dans la release « derniere ».

## Serveur

Le dossier `serveur/` contient l'installateur du cerveau de Jarvis sur un serveur Linux (par exemple Oracle Cloud gratuit).
Le code de Jarvis et les données ne sont pas dans ce dépôt : c'est le PC qui les envoie au serveur, par le réseau privé Tailscale.
