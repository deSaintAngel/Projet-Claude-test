# Reprendre la main sur son PC depuis son téléphone (relancer Claude ou un autre programme)

*Recherche du 07/12/2026. Système de ton PC inconnu : les réglages sont donnés pour **Windows**, avec des notes pour Mac/Linux.*

## L'essentiel en une phrase

Il faut **deux outils complémentaires** : la fonction **Remote Control de Claude** (pour discuter avec Claude depuis l'appli Claude du téléphone) **et** une appli de **bureau à distance** comme **Chrome Remote Desktop** (pour voir l'écran du PC et relancer n'importe quoi, y compris Claude s'il s'est fermé) — plus quelques **réglages du PC** pour qu'il reste allumé et joignable.

Pourquoi deux ? Remote Control ne fait que « prolonger » une session Claude **déjà ouverte** sur le PC : si Claude est fermé ou planté, le téléphone ne peut pas le rouvrir tout seul. Il faut donc un second accès, plus général, pour relancer.

---

## 1. Les options, de la plus simple à la plus technique

### Option A — Claude Remote Control (piloter Claude lui-même)

**Ce que c'est :** une fonction de Claude Code. Claude tourne sur ton PC (tes fichiers restent chez toi), et ton téléphone sert de « fenêtre » sur cette session, via l'appli Claude ou un navigateur.

**Comment l'activer :**
- Dans un terminal : `claude remote-control` (raccourci `claude rc`). Le programme reste ouvert et attend. Appuie sur **Espace** pour afficher un **QR code** : tu le scannes avec le téléphone, ça ouvre la session dans l'appli Claude.
- Ou dans une session déjà ouverte : taper `/remote-control` (ou `/rc`). L'historique de la conversation suit.
- Pour que **toutes** les sessions soient automatiquement joignables : `/config` → **« Enable Remote Control for all sessions »** = on. Dans l'appli Claude Desktop : **Réglages → Code → « Connect new sessions to Remote Control »**.

**Conditions :** abonnement Pro, Max, Ultra, Team ou Enterprise (pas avec une clé API). Être connecté via `/login`.

**Limites importantes (d'après la doc officielle) :**
- Terminal fermé ou Claude arrêté → la session est **hors ligne** jusqu'à ce que tu la relances sur le PC.
- PC en veille ou coupure réseau → une session normale **se reconnecte toute seule** au réveil.
- En mode serveur (`claude remote-control`), après **~10 minutes sans réseau, le programme s'arrête**.
- On peut reprendre la dernière session avec `claude remote-control --continue` pendant **environ 4 heures** après l'arrêt.
- Les fenêtres de confirmation (permissions) restent ouvertes jusqu'à ta réponse ; les autres se ferment après 5 min.

**Sécurité :** le PC ne fait que des connexions **sortantes** (aucun port ouvert chez toi). Option à activer : **« Require trusted devices »** (seuls tes appareils enregistrés, avec Face ID / empreinte / Windows Hello, peuvent se connecter). La conversation transite et est stockée chez Anthropic ; l'exécution reste sur ton PC.

**À savoir :**
- **Dispatch** (envoyer une tâche du téléphone à Claude Desktop) est **en cours de retrait** et n'est plus proposé aux nouveaux utilisateurs → ne pas bâtir dessus.
- **Channels** (parler à Claude via Telegram/Discord) existe en avant-première, mais a la même limite : il faut que la session soit **déjà en marche**.

### Option B — Bureau à distance (voir l'écran, tout relancer)

C'est **l'outil de secours universel** : tu vois l'écran du PC sur ton téléphone et tu touches/cliques comme si tu y étais.

| Appli | Prix | Points forts | Points faibles |
|---|---|---|---|
| **Chrome Remote Desktop** ⭐ | Gratuit | Le plus simple à installer, fonctionne même sur l'écran de connexion Windows, aucun réglage réseau | Ne sait pas réveiller un PC en veille ; compte Google obligatoire |
| **RustDesk** | Gratuit, open source | Logiciel libre, s'installe comme un « service » (marche après redémarrage), mot de passe permanent | Un peu plus de réglages ; sur iPhone il sert seulement de télécommande (normal pour ton usage) |
| **AnyDesk / TeamViewer** | Gratuit en usage perso | Fluides, rapides | Peuvent te soupçonner d'usage pro et limiter les sessions |
| **Bureau à distance Microsoft** (appli « Windows App ») | Gratuit | Intégré à Windows | Le PC doit être en **Windows Pro** ; demande plus de réglages réseau |

**Recommandation : Chrome Remote Desktop** pour l'ergonomie (installation en 5 minutes). **RustDesk** si tu préfères du libre.

**Réglage Chrome Remote Desktop :**
1. Sur le PC, aller sur remotedesktop.google.com/access → « Configurer l'accès à distance » → installer → choisir un **code PIN d'au moins 6 chiffres**.
2. Sur le téléphone, installer l'appli **Chrome Remote Desktop**, se connecter avec **le même compte Google**.
3. Toucher le nom du PC → taper le PIN.
4. Activer la **validation en deux étapes** sur le compte Google (c'est lui qui protège l'accès).

### Option C — Terminal sur le téléphone (pour les plus techniques)

Plus léger qu'un bureau à distance : tu ouvres directement une ligne de commande du PC sur ton téléphone, et tu relances Claude en une commande (ou en un « bouton » enregistré).

- **Tailscale** (gratuit en usage perso, appareils illimités) : crée un réseau privé entre ton téléphone et ton PC, sans ouvrir de port sur ta box. Sur Windows, activer **« Run unattended »** dans le menu Tailscale pour qu'il marche même sans session ouverte.
- **Accès en ligne de commande (SSH)** : sur Mac/Linux, Tailscale le fournit directement (`tailscale set --ssh`). Sur Windows, il faut activer le **serveur OpenSSH** intégré à Windows (et le limiter au réseau Tailscale).
- **Termius** (appli téléphone) : client SSH ergonomique ; on peut enregistrer des « snippets » (commandes prêtes à lancer). *Je n'ai pas pu confirmer si les snippets sont inclus dans la version gratuite.*
- **tmux** (Mac/Linux/WSL) : garde le programme vivant si ton téléphone perd la connexion ; tu te « raccroches » ensuite à la même session.

### Option bonus — laisser Claude agir sur ton PC depuis une session lancée du téléphone

Dans l'appli **Claude Desktop : Réglages → Claude Code → Remote Control**, on peut choisir des **dossiers de ton PC** à partager. Une session Claude Code ouverte depuis le téléphone peut alors **demander** à utiliser ce dossier (tu dois accepter à chaque fois), et y lancer des commandes. *Tu n'as aucun dossier partagé pour l'instant ; à tester si ça t'intéresse. Il faut que Claude Desktop soit ouvert sur le PC.*

---

## 2. Ce qu'il faut paramétrer sur le PC (liste à cocher)

### a) Pour qu'il reste joignable
- [ ] **Veille : « Jamais »** quand il est branché (Paramètres → Système → Alimentation). L'écran, lui, peut s'éteindre sans problème.
- [ ] Désactiver la **mise en veille prolongée** (hibernation).
- [ ] **Windows Update** : régler les « heures d'activité » pour éviter un redémarrage surprise au mauvais moment — et prévoir ce qui se relance tout seul après (voir c).
- [ ] Câble Ethernet plutôt que Wi-Fi si possible (plus stable, indispensable pour le réveil à distance).

### b) Pour pouvoir le rallumer à distance
- **S'il est en veille ou éteint proprement → « Wake-on-LAN » (réveil par le réseau) :**
  - Dans le **BIOS** : activer « Wake on LAN » / « Power On By PCI-E ».
  - Dans Windows : **Gestionnaire de périphériques → carte réseau → Gestion de l'alimentation** : cocher « Autoriser ce périphérique à sortir l'ordinateur de la veille » + dans « Avancé » activer **« Wake on Magic Packet »**.
  - Désactiver le **démarrage rapide** de Windows.
  - Donner au PC une **adresse IP fixe** dans ta box.
  - ⚠️ Le réveil ne passe **pas** directement par Internet ni par Tailscale : il faut un **petit appareil toujours allumé chez toi** (ex. Raspberry Pi avec l'appli UpSnap) qui envoie le signal de réveil, et que tu commandes depuis le téléphone. Certaines box Internet le proposent aussi.
- **Solution « bricolage simple » : prise connectée + réglage BIOS**
  - BIOS : **« Restore on AC Power Loss » = « Power On »** (le PC s'allume tout seul quand le courant revient).
  - Tu coupes puis remets la prise connectée depuis ton téléphone → le PC démarre.
  - ⚠️ Ne marche que si le PC est **vraiment hors tension** (coupure de courant), pas après un arrêt normal sur certains modèles ; et couper le courant d'un PC allumé est brutal (à réserver aux cas bloqués).

### c) Pour que tout redémarre tout seul après un redémarrage
- [ ] Chrome Remote Desktop / RustDesk tournent comme **service** : ils marchent dès l'écran de connexion, rien à faire.
- [ ] **Relancer Claude automatiquement** : créer une tâche dans le **Planificateur de tâches** de Windows, déclenchée « à l'ouverture de session », qui lance un petit script en boucle. Exemple (à adapter et **à tester**) :

  ```powershell
  # relance-claude.ps1 — relance Claude Remote Control s'il s'arrête
  Set-Location "C:\chemin\vers\ton-projet"
  while ($true) {
      claude remote-control --name "PC-maison"
      Start-Sleep -Seconds 30   # petite pause avant de relancer
  }
  ```
  La boucle est utile parce que le mode serveur **s'arrête tout seul après ~10 min sans réseau** : le script le relance. Il faut avoir lancé une fois `claude remote-control` à la main dans ce dossier pour accepter la question « Trust this directory? ».
- [ ] **Connexion automatique à Windows** (optionnel) : `netplwiz` → décocher « Les utilisateurs doivent entrer un nom d'utilisateur et un mot de passe ». Utile pour que Claude se relance après un redémarrage **sans** que tu te connectes, mais **moins sûr** (quiconque allume le PC y entre). Peut ne pas être proposé sur certains Windows 11 avec compte Microsoft. Alternative : te connecter via Chrome Remote Desktop, qui fonctionne sur l'écran de connexion.

### d) Sécurité
- [ ] PIN / mots de passe longs et uniques (≥ 6 chiffres pour Chrome Remote Desktop).
- [ ] Validation en deux étapes sur les comptes Google, Claude, Tailscale.
- [ ] Claude : activer **« Require trusted devices »**.
- [ ] Ne **jamais** ouvrir de port sur ta box : toutes les solutions ci-dessus s'en passent.

## 3. Sur le téléphone
- **Claude** (pour Remote Control).
- **Chrome Remote Desktop** (ou RustDesk).
- Optionnel : **Tailscale** + **Termius**.
- Optionnel : l'appli de ta prise connectée, ou l'accès à ton appareil de réveil (UpSnap).

## 4. Montage recommandé

| Situation | Ce que tu fais depuis le téléphone |
|---|---|
| Claude tourne, tu veux lui parler | Appli **Claude** (Remote Control) |
| Claude s'est fermé / planté | Si le script de relance est en place : rien, il revient seul en ~30 s. Sinon : **Chrome Remote Desktop** → tu relances à la main |
| Un autre programme à relancer | **Chrome Remote Desktop** |
| Le PC ne répond plus du tout | Réveil à distance (Wake-on-LAN via un relais) ou prise connectée + BIOS |

## Ce que je n'ai pas pu vérifier
- Ton système (Windows / Mac / Linux) et ton téléphone (iPhone / Android) : à me dire pour affiner.
- Si, depuis le téléphone, on peut **créer une nouvelle** session Claude sur le PC en mode serveur : la doc ne le dit pas clairement.
- Si les « snippets » de Termius sont gratuits.
- Le script PowerShell ci-dessus n'a **pas** été exécuté (pas d'accès à ton PC) : à tester chez toi.

## Sources
- Claude Remote Control (doc officielle) : https://code.claude.com/docs/en/remote-control
- Claude Code Channels (Telegram/Discord) : https://code.claude.com/docs/en/channels
- Dispatch (Cowork) : https://support.claude.com/en/articles/13947068-assign-tasks-to-claude-from-anywhere
- Chrome Remote Desktop (aide Google) : https://support.google.com/chrome/answer/1649523
- Chrome Remote Desktop sans surveillance : https://www.helpwire.app/blog/how-to-enable-crd-unattended-access/
- RustDesk accès sans surveillance : https://rustdesk.com/blog/rustdesk-unattended-access-setup
- Comparatif gratuit : https://www.techradar.com/best/best-free-remote-desktop-software
- Applis mobiles de bureau à distance : https://www.anyviewer.com/how-to/best-mobile-remote-desktop-app-2996.html
- Tailscale + Termius + Claude Code : https://dev.to/kaikina/claude-code-from-my-phone-tailscale-termius-and-the-whole-machine-in-my-pocket-28ob
- iPhone + Tailscale + tmux : https://johnoct.github.io/blog/2026/02/09/iphone-remote-coding-tailscale-tmux-terminus
- Tarifs Tailscale : https://tailscale.com/pricing
- Installer Tailscale sur Windows : https://tailscale.com/docs/install/windows.md
- OpenSSH sur Windows (Microsoft) : https://learn.microsoft.com/windows-server/administration/openssh/openssh_install_firstuse
- Termius snippets : https://docs.termius.com/terminal/snippets
- Wake-on-LAN via Tailscale (UpSnap) : https://tailscale.com/blog/wake-on-lan-tailscale-upsnap
- Wake-on-LAN, guide Dell : https://www.dell.com/support/kbdoc/en-us/000129137/wake-on-lan-wol-troubleshooting-best-practices
- Wake-on-LAN, guide Intel : https://www.intel.com/content/www/us/en/support/articles/000059062/wireless.html
- BIOS « Restore AC Power Loss » (ASUS) : https://www.asus.com/uk/support/faq/1049855/
- Planificateur de tâches + PowerShell : https://learn.microsoft.com/en-us/powershell/module/scheduledtasks/new-scheduledtasksettingsset
