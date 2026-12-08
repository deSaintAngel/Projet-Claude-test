# Reprendre la main sur son PC Windows depuis son téléphone Android (relancer Claude ou un autre programme)

*Recherche du 07/12/2026. Matériel : **PC sous Windows** + **téléphone Android**.*

## L'essentiel en une phrase

Il faut **deux outils** : la fonction **Remote Control de Claude**, pour parler à Claude depuis l'appli Claude du téléphone, et **Chrome Remote Desktop**, pour voir l'écran du PC sur le téléphone et relancer n'importe quoi, Claude compris s'il s'est fermé. Il faut aussi **régler Windows** pour que le PC reste allumé, joignable et relance Claude tout seul.

Pourquoi deux outils ? Remote Control ne fait que « prolonger » une session Claude **déjà ouverte** sur le PC. Si Claude est fermé ou a planté, le téléphone ne peut pas le rouvrir. Il faut donc un second accès, plus général, pour relancer.

---

## 1. Les applis à installer

### Sur le téléphone Android (Play Store)

| Appli | À quoi elle sert | Obligatoire ? |
|---|---|---|
| **Claude** | Parler à Claude qui tourne sur le PC (Remote Control) | Oui |
| **Chrome Remote Desktop** | Voir et piloter l'écran du PC | Oui |
| **L'appli de ta box** (Freebox, Bbox…) | Réveiller le PC à distance, si ta box le permet | Recommandé |
| **Tailscale** + **Termius** | Ligne de commande du PC sur le téléphone | Optionnel (plus technique) |

### Sur le PC Windows

| Logiciel | À quoi il sert |
|---|---|
| **Claude Code** (déjà installé) | Avec la fonction Remote Control |
| **Chrome Remote Desktop** (hôte) | Accès à l'écran depuis le téléphone |
| Optionnel : **Tailscale** + **serveur OpenSSH** de Windows | Pour l'accès en ligne de commande |

---

## 2. Option A — Claude Remote Control (piloter Claude lui-même)

**Ce que c'est :** une fonction de Claude Code. Claude tourne sur ton PC (tes fichiers restent chez toi), et ton téléphone sert de « fenêtre » sur cette session, via l'appli Claude.

**Comment l'activer :**
- Dans PowerShell, dans le dossier de ton projet : `claude remote-control` (raccourci `claude rc`). Le programme reste ouvert et attend. Appuie sur **Espace** pour afficher un **QR code**, que tu scannes avec le téléphone : la session s'ouvre dans l'appli Claude.
- Ou, dans une session Claude déjà ouverte : taper `/remote-control` (ou `/rc`). L'historique de la conversation suit.
- Pour que **toutes** tes sessions soient joignables automatiquement : `/config`, puis mettre **« Enable Remote Control for all sessions »** sur on. Dans l'appli Claude Desktop : **Réglages → Code → « Connect new sessions to Remote Control »**.

**Conditions :** abonnement Pro, Max, Ultra, Team ou Enterprise (pas avec une clé API). Être connecté via `/login`.

**Limites importantes (doc officielle) :**
- Fenêtre PowerShell fermée ou Claude arrêté → la session est **hors ligne** jusqu'à ce que tu la relances sur le PC.
- PC en veille ou coupure réseau → une session normale **se reconnecte toute seule** au réveil.
- En mode serveur (`claude remote-control`), après **~10 minutes sans réseau, le programme s'arrête**. D'où le script de relance du §5.
- `claude remote-control --continue` reprend la dernière session pendant **environ 4 heures** après l'arrêt.
- Les demandes de permission restent ouvertes jusqu'à ta réponse ; les autres fenêtres se ferment au bout de 5 min.

**Sécurité :** le PC ne fait que des connexions **sortantes** (aucun port ouvert chez toi). Active **« Require trusted devices »** : seuls tes appareils enregistrés (empreinte ou visage sur Android, Windows Hello sur le PC) pourront se connecter. La conversation transite et est stockée chez Anthropic ; l'exécution reste sur ton PC.

**À savoir :**
- **Dispatch** (envoyer une tâche du téléphone à Claude Desktop) est **en cours de retrait** et n'est plus proposé aux nouveaux utilisateurs → ne pas bâtir dessus.
- **Channels** (parler à Claude via Telegram ou Discord) existe en avant-première, mais a la même limite : la session doit être **déjà en marche**.

---

## 3. Option B — Chrome Remote Desktop (voir l'écran, tout relancer) ⭐

C'est **l'outil de secours universel** : tu vois l'écran du PC sur ton téléphone et tu touches comme si tu étais devant.

**Pourquoi lui :** gratuit, installé en 5 minutes, aucun réglage de ta box, fonctionne **même sur l'écran de connexion Windows** (après un redémarrage).

**Mise en place :**
1. Sur le PC, dans Chrome : **remotedesktop.google.com/access** → « Configurer l'accès à distance » → installer → choisir un **code PIN d'au moins 6 chiffres**.
2. Sur le téléphone : appli **Chrome Remote Desktop**, connectée avec **le même compte Google**.
3. Toucher le nom du PC → taper le PIN.
4. Activer la **validation en deux étapes** sur le compte Google (c'est lui qui protège l'accès).

**Astuce ergonomie :** mets sur le bureau Windows un **gros raccourci « Relancer Claude »** (voir §5). Depuis le téléphone, il suffit alors de le toucher, au lieu de taper des commandes sur un petit écran.

**Limite :** il ne sait pas réveiller un PC en veille ou éteint (voir §6).

**Alternatives :**
| Appli | Pour | Contre |
|---|---|---|
| **RustDesk** | Gratuit, logiciel libre, s'installe comme « service » (marche après redémarrage) | Un peu plus de réglages |
| **AnyDesk / TeamViewer** | Fluides | Peuvent soupçonner un usage pro et limiter les sessions |
| **Bureau à distance Microsoft** (appli « Windows App ») | Intégré à Windows | Exige **Windows Pro** (vérifier dans Paramètres → Système → Informations système) et plus de réglages réseau |

---

## 4. Option C — Ligne de commande sur le téléphone (plus technique, optionnel)

Plus léger qu'un bureau à distance : tu ouvres directement une ligne de commande du PC sur ton téléphone.

- **Tailscale** (gratuit en usage perso, appareils illimités) : crée un réseau privé entre le téléphone et le PC, sans ouvrir de port sur ta box. Sur Windows, activer **« Run unattended »** dans le menu Tailscale (icône près de l'horloge) pour qu'il marche même sans session ouverte.
- **Serveur OpenSSH de Windows** : l'accès en ligne de commande. Il faut l'activer, car Tailscale ne le fournit pas sous Windows (Paramètres → Système → Fonctionnalités facultatives → « Serveur OpenSSH »), puis le limiter au réseau Tailscale dans le pare-feu.
- **Termius** (appli Android) : on y enregistre le PC et des commandes prêtes à lancer (« snippets »). *Je n'ai pas pu confirmer si les snippets sont gratuits.*

⚠️ **Particularité Windows :** un programme lancé directement par cette ligne de commande **meurt quand la connexion du téléphone se coupe** (l'outil `tmux` qui évite ça n'existe pas sous Windows). L'astuce est de **ne pas lancer Claude directement**, mais de déclencher la tâche planifiée du §5, qui tourne dans ta session Windows et survit à la déconnexion :

```
schtasks /run /tn "RelanceClaude"
```

*Non testé : à vérifier chez toi.*

---

## 5. Relancer Claude automatiquement (le cœur du montage)

**Principe :** un petit script relance Claude Remote Control dès qu'il s'arrête, et Windows le démarre à l'ouverture de ta session.

### a) Le script

Crée le fichier `C:\Scripts\relance-claude.ps1` :

```powershell
# relance-claude.ps1 — relance Claude Remote Control s'il s'arrête
Set-Location "C:\chemin\vers\ton-projet"
while ($true) {
    claude remote-control --name "PC-maison"
    Start-Sleep -Seconds 30   # petite pause avant de relancer
}
```

- Lance une fois `claude remote-control` **à la main** dans ce dossier, pour répondre « oui » à la question « Trust this directory? ».
- Si Windows dit que `claude` est introuvable, remplace-le par son chemin complet (en général `C:\Users\TON_NOM\.local\bin\claude.exe`).
- *Script non testé (je n'ai pas accès à ton PC) : à essayer d'abord à la main.*

### b) La tâche planifiée

**Planificateur de tâches → Créer une tâche…**
- **Général** : nom `RelanceClaude` ; laisser « N'exécuter que si l'utilisateur est connecté » (pour que la fenêtre apparaisse dans ta session).
- **Déclencheurs** : « À l'ouverture de session » de ton compte.
- **Actions** : « Démarrer un programme » → programme `powershell.exe`, arguments `-ExecutionPolicy Bypass -File C:\Scripts\relance-claude.ps1`.
- **Conditions** : si c'est un portable, décocher « Ne démarrer la tâche que si l'ordinateur est relié au secteur ».
- **Paramètres** :
  - **décocher « Arrêter la tâche si elle s'exécute plus de 3 jours »** (sinon Windows coupe la boucle au bout de 3 jours) ;
  - « Si la tâche s'exécute déjà » → **« Ne pas démarrer une nouvelle instance »** (évite d'avoir deux Claude).

### c) Le bouton « Relancer Claude » sur le bureau

Clic droit sur le bureau → Nouveau → Raccourci → cible : `schtasks /run /tn "RelanceClaude"` → nom : « Relancer Claude ». Depuis Chrome Remote Desktop, un toucher suffit.

**Si Claude est figé (fenêtre ouverte mais plus de réponse) :** ferme sa fenêtre via Chrome Remote Desktop ; la boucle le relance seule en 30 secondes.

---

## 6. Rallumer le PC à distance

### a) Le plus simple pour toi : la box internet
Plusieurs box françaises savent envoyer le signal de réveil (**Wake-on-LAN**) au PC :
- **Freebox** : cocher « Wake on LAN » / « Proxy Wake on LAN » dans les réglages de la box ; le réveil se lance depuis l'**appli Freebox** sur Android. Des utilisateurs signalent que ça marche en Wi-Fi à la maison mais pas toujours depuis la 4G : à tester.
- **Bbox (Bouygues)** : fonction **« Proxy WOL »**, prévue pour le réveil depuis Internet.
- **Livebox (Orange)** : possible mais plus bricolé (redirection de port + appli « Wake on LAN » sur Android) et pas toujours fiable.

### b) Ce qu'il faut régler sur le PC pour le réveil
- **BIOS** (touche Suppr/F2 au démarrage) : activer « Wake on LAN » / « Power On By PCI-E ».
- **Windows** : Gestionnaire de périphériques → ta carte réseau → onglet **Gestion de l'alimentation** : cocher « Autoriser ce périphérique à sortir l'ordinateur du mode veille » ; onglet **Avancé** : activer **« Wake on Magic Packet »**.
- Désactiver le **démarrage rapide** (Panneau de configuration → Options d'alimentation → « Choisir l'action des boutons d'alimentation »).
- PC branché en **câble Ethernet** (le réveil en Wi-Fi est peu fiable).
- Donner au PC une **adresse IP fixe** dans les réglages de ta box.

### c) Plan B : prise connectée + réglage BIOS
- BIOS : **« Restore on AC Power Loss » = « Power On »** (le PC démarre quand le courant revient).
- Tu coupes puis rallumes la prise depuis ton téléphone → le PC démarre.
- ⚠️ Couper le courant d'un PC allumé est brutal : à réserver au PC complètement bloqué. Sur certains modèles, ça ne marche pas après un arrêt normal.

---

## 7. Réglages Windows (liste à cocher)

### Rester joignable
- [ ] Paramètres → Système → **Alimentation** : mise en veille **« Jamais »** quand il est branché (l'écran peut s'éteindre).
- [ ] Portable : « Lorsque je ferme le capot » → **« Ne rien faire »** quand il est branché.
- [ ] Désactiver la **mise en veille prolongée** (hibernation).
- [ ] **Windows Update** → « Heures d'activité » pour éviter un redémarrage surprise au mauvais moment.

### Après un redémarrage
- [ ] Chrome Remote Desktop marche dès l'écran de connexion : tu peux te connecter à ta session à distance, et la tâche planifiée relance alors Claude.
- [ ] **Optionnel — connexion automatique** (pour que Claude se relance sans que tu ouvres la session) :
  1. Paramètres → Comptes → Options de connexion → désactiver **« Pour une sécurité renforcée, autoriser uniquement la connexion Windows Hello »** (sinon la case suivante n'apparaît pas).
  2. Touche Windows + R → `netplwiz` → décocher **« Les utilisateurs doivent entrer un nom d'utilisateur et un mot de passe »** → taper ton mot de passe.
  3. ⚠️ **Moins sûr** : quiconque allume le PC entre dans ta session. Certains utilisateurs signalent un conflit avec le code PIN ou l'empreinte.

### Sécurité
- [ ] PIN Chrome Remote Desktop d'au moins 6 chiffres, différent de tes autres codes.
- [ ] Validation en deux étapes sur Google, Claude, Tailscale.
- [ ] Claude : activer **« Require trusted devices »**.
- [ ] Ne **jamais** ouvrir de port sur ta box pour ces outils : aucun n'en a besoin (seule la Livebox l'exige pour le réveil).

---

## 8. Réglages Android

- [ ] **Claude** : autoriser les **notifications** (pour voir quand Claude demande une permission).
- [ ] **Tailscale** (si utilisé) : Paramètres → Applis → Tailscale → Batterie → **« Sans restriction »** ; Paramètres → Réseau → VPN → Tailscale → **« VPN permanent »**. Sur Samsung, Xiaomi, OnePlus, Huawei, retirer aussi Tailscale de l'économiseur de batterie de la marque, qui coupe les applis agressivement.
- [ ] Placer les icônes **Claude** et **Chrome Remote Desktop** côte à côte sur l'écran d'accueil.

---

## 9. Qui fait quoi : le montage final

| Situation | Ce que tu fais depuis le téléphone |
|---|---|
| Claude tourne, tu veux lui parler | Appli **Claude** |
| Claude s'est fermé ou a planté | Rien : la boucle le relance en ~30 s. Sinon : **Chrome Remote Desktop** → bouton « Relancer Claude » |
| Claude est figé | **Chrome Remote Desktop** → fermer sa fenêtre (la boucle le relance) |
| Un autre programme à relancer | **Chrome Remote Desktop** |
| Le PC est en veille ou éteint | **Appli de ta box** (Wake-on-LAN) |
| Le PC est complètement bloqué | **Prise connectée** (si BIOS réglé) |

## Ce que je n'ai pas pu vérifier
- **Ta box** (Free, Bouygues, Orange, SFR ?) : le réveil à distance en dépend.
- Si ton Windows est **Famille ou Pro** : ça ne change que l'option « Bureau à distance Microsoft ».
- Le script, la tâche planifiée et la commande `schtasks` n'ont **pas été exécutés** (pas d'accès à ton PC).
- Si, depuis le téléphone, on peut **créer une nouvelle** session Claude sur le PC en mode serveur : la doc ne le dit pas clairement.
- Si les « snippets » de Termius sont gratuits.

## Sources
- Claude Remote Control (doc officielle) : https://code.claude.com/docs/en/remote-control
- Claude Code sur Windows (installation) : https://code.claude.com/docs/en/setup
- Claude Code Channels (Telegram/Discord) : https://code.claude.com/docs/en/channels
- Dispatch (Cowork) : https://support.claude.com/en/articles/13947068-assign-tasks-to-claude-from-anywhere
- Chrome Remote Desktop (aide Google) : https://support.google.com/chrome/answer/1649523
- Chrome Remote Desktop sans surveillance : https://www.helpwire.app/blog/how-to-enable-crd-unattended-access/
- RustDesk accès sans surveillance : https://rustdesk.com/blog/rustdesk-unattended-access-setup
- Comparatif gratuit : https://www.techradar.com/best/best-free-remote-desktop-software
- Applis mobiles de bureau à distance : https://www.anyviewer.com/how-to/best-mobile-remote-desktop-app-2996.html
- Tailscale + Termius + Claude Code : https://dev.to/kaikina/claude-code-from-my-phone-tailscale-termius-and-the-whole-machine-in-my-pocket-28ob
- Tarifs Tailscale : https://tailscale.com/pricing
- Installer Tailscale sur Windows : https://tailscale.com/docs/install/windows.md
- Tailscale + SSH vers Windows : https://dev.to/siddharth_magesh_e12b8505/secure-remote-access-to-a-windows-machine-from-debian-using-ssh-and-tailscale-4og
- Tailscale Android qui se déconnecte : https://forum.tailscale.com/t/android-constantly-stopping/4689
- Android qui coupe les VPN (Proton) : https://protonvpn.com/support/android-killing-proton-vpn
- OpenSSH sur Windows (Microsoft) : https://learn.microsoft.com/windows-server/administration/openssh/openssh_install_firstuse
- Termius snippets : https://docs.termius.com/terminal/snippets
- `schtasks /run` (Microsoft) : https://learn.microsoft.com/en-us/windows-server/administration/windows-commands/schtasks-run
- Planificateur de tâches + PowerShell : https://learn.microsoft.com/en-us/powershell/module/scheduledtasks/new-scheduledtasksettingsset
- Bbox Proxy WOL : https://www.bbox-mag.fr/box/proxy-wol-bbox-wake-on-lan/47766647
- Freebox réveil à distance : https://www.universfreebox.com/?p=539044
- Freebox WoL, retours d'utilisateurs : https://www.nas-forum.com/forum/topic/78216-free-et-proxy-wol-question-pour-ceux-qui-lutilisent/
- Livebox WoL : https://communaute.orange.fr/t5/Livebox/Envoyer-a-distance-un-Wake-On-Lan-a-un-ordinateur-avec-une/m-p/3321577
- Wake-on-LAN, guide Dell : https://www.dell.com/support/kbdoc/en-us/000129137/wake-on-lan-wol-troubleshooting-best-practices
- Wake-on-LAN, guide Intel : https://www.intel.com/content/www/us/en/support/articles/000059062/wireless.html
- BIOS « Restore AC Power Loss » (ASUS) : https://www.asus.com/uk/support/faq/1049855/
- Case netplwiz absente sous Windows 11 : https://pureinfotech.com/fix-users-must-enter-name-password-option-missing-windows-10/
