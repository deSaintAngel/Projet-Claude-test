# Projet « bureau à distance » — synthèse de reprise pour une session Claude locale

*Rédigée le 08/12/2026 à la fin d'une session Claude Code dans le cloud. Cette session n'avait **aucun accès au PC** : tout ce qui suit est de la **recherche**, rien n'a été installé ni testé.*

## 1. Le but

Depuis son **téléphone Android**, l'utilisateur veut pouvoir reprendre la main sur son **PC Windows** pour **relancer Claude Code** ou n'importe quel autre programme, avec une solution **pratique et ergonomique**.

## 2. Ce qu'on sait du matériel

| Élément | Connu ? |
|---|---|
| PC | **Windows** (édition Famille ou Pro : **inconnue**) |
| Téléphone | **Android** (marque inconnue) |
| Box internet | **Inconnue** (Free, Bouygues, Orange, SFR ?). Question posée, sans réponse. Elle décide comment réveiller le PC à distance |
| Claude Code sur le PC | Supposé installé, **à vérifier** (`claude --version`) |
| PC fixe ou portable, Ethernet ou Wi-Fi | Inconnu |

## 3. Les fichiers de ce dossier

- `recherche-controle-pc-depuis-telephone.md` : **le rapport complet**, avec pas-à-pas, réglages, listes à cocher et sources. C'est la référence : le lire avant d'agir.
- `scripts/relance-claude.ps1` (encodé en UTF-8 avec BOM pour que Windows PowerShell lise bien les accents) : un **modèle** de script qui relance Claude Remote Control en boucle. **Jamais exécuté.** Le chemin du projet est à remplacer.
- Copie en ligne : dépôt GitHub `deSaintAngel/Projet-Claude-test`, branche `ccr-53ee9001-wh0hcn`, dossier `projet-bureau-a-distance/`. Demande de fusion n°2, en brouillon.

## 4. Le montage recommandé (résultat de la recherche)

1. **Claude Remote Control**, pour parler à Claude depuis l'appli Claude du téléphone : `claude remote-control` (mode serveur, QR code avec Espace) ou `/rc` dans une session. Option `/config` → « Enable Remote Control for all sessions ».
   - Limite : il **ne rouvre pas** une session fermée.
   - En mode serveur, il **s'arrête seul après ~10 min sans réseau** (doc officielle).
2. **Chrome Remote Desktop**, pour voir l'écran du PC depuis le téléphone et tout relancer. Gratuit, fonctionne dès l'écran de connexion Windows.
3. **Un script en boucle** (`relance-claude.ps1`) lancé par une **tâche planifiée** « À l'ouverture de session », nommée `RelanceClaude`. Il relance Claude dès qu'il s'arrête.
4. **Un raccourci sur le bureau** « Relancer Claude » → `schtasks /run /tn "RelanceClaude"`. Un toucher depuis Chrome Remote Desktop suffit.
5. **Réglages Windows** : veille « Jamais » sur secteur, hibernation coupée, capot « Ne rien faire » si c'est un portable, heures d'activité Windows Update.
6. **Réveil à distance (Wake-on-LAN)** via l'appli de la box (Freebox, Bbox), avec le réglage BIOS et le réglage de la carte réseau. Plan B : une prise connectée et l'option BIOS « Restore on AC Power Loss = Power On ».
7. **Sécurité** : PIN Chrome Remote Desktop d'au moins 6 chiffres, validation en deux étapes (Google, Claude), option Claude « Require trusted devices », **aucun port ouvert sur la box**.

**Écartés, et pourquoi :**
- **Dispatch** : en cours de retrait chez Anthropic.
- **Channels** (Telegram/Discord) : exige une session déjà active.
- **Bureau à distance Microsoft** : exige Windows Pro.
- **Tailscale + OpenSSH + Termius** : gardé en option avancée. Sous Windows, un programme lancé en SSH meurt à la déconnexion (pas de `tmux`), d'où l'idée de passer par `schtasks /run`.

## 5. Ce qui n'est PAS vérifié (à prouver sur le PC, pas à supposer)

- Le script `relance-claude.ps1` : jamais exécuté.
- Si `claude` est dans le PATH quand la tâche planifiée le lance. Sinon, mettre le chemin complet, souvent `%USERPROFILE%\.local\bin\claude.exe`.
- Si `schtasks /run /tn "RelanceClaude"` lancé en SSH ouvre bien Claude dans la session Windows de l'utilisateur.
- Si le téléphone peut **créer** une nouvelle session Claude sur le PC en mode serveur : la doc n'est pas claire.
- Le Wake-on-LAN depuis la 4G avec la box de l'utilisateur. Des retours de forums signalent des échecs avec la Freebox.
- Si les « snippets » de Termius sont gratuits.
- Les numéros de version minimum de Claude Code pour Remote Control : relire la doc officielle (https://code.claude.com/docs/en/remote-control) plutôt que de se fier au rapport.

## 6. Prochaines étapes, dans l'ordre

Chaque étape se termine par un **test réel** fait avec l'utilisateur, en lisant ce que le système rend. On ne déclare rien « fait » sans l'avoir vu marcher.

1. **État des lieux** : `claude --version`, `winver` (édition de Windows), type de box, PC fixe ou portable, câble ou Wi-Fi.
2. **Remote Control à la main** : dans le dossier de projet choisi, lancer `claude remote-control`, accepter « Trust this directory? », scanner le QR code, envoyer un message depuis le téléphone.
3. **Chrome Remote Desktop** : installer l'hôte, choisir le PIN, se connecter depuis le téléphone. Refaire le test **après un redémarrage**, depuis l'écran de connexion.
4. **Script de relance** : adapter `scripts/relance-claude.ps1` (chemin du projet), le copier dans `C:\Scripts\`, le lancer à la main, fermer Claude, et vérifier qu'il revient en ~30 s.
5. **Tâche planifiée `RelanceClaude`** :
   - déclencheur « À l'ouverture de session » ;
   - **décocher l'arrêt automatique après 3 jours** ;
   - « Ne pas démarrer une nouvelle instance » si elle tourne déjà ;
   - test : fermer puis rouvrir la session ; lancer `schtasks /run` deux fois et vérifier qu'il n'y a **pas** deux Claude.
6. **Raccourci bureau** « Relancer Claude », puis test depuis le téléphone.
7. **Réglages d'alimentation**, après accord de l'utilisateur ; vérifier ensuite que le PC ne s'endort plus.
8. **Réveil à distance** : selon la box. Le réglage BIOS demande que l'utilisateur soit **devant le PC**.
9. **Sécurité** : trusted devices, validation en deux étapes.
10. **Optionnel, seulement si l'utilisateur le demande** : connexion automatique (`netplwiz`, moins sûr ; désactiver d'abord « autoriser uniquement Windows Hello »), Tailscale + OpenSSH.

## 7. Règles pour la session qui reprend

- **Demander l'accord** de l'utilisateur avant tout changement système : BIOS, alimentation, connexion automatique, pare-feu, services, tâches planifiées. C'est lui qui tranche.
- **Ne jamais supposer un résultat** : exécuter réellement et lire la sortie.
- Répondre en **français simple** : l'essentiel d'abord, chaque terme technique expliqué en mots courants.
- Mettre à jour la section 5 au fur et à mesure : ce qui a été vérifié, et ce qui a échoué.
