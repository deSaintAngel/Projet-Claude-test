# relance-claude.ps1 — relance Claude Remote Control dès qu'il s'arrête.
#
# MODÈLE NON TESTÉ : à essayer d'abord à la main avant de le brancher
# sur une tâche planifiée (voir CLAUDE.md, étapes 4 et 5).
#
# 1. Remplacer le chemin ci-dessous par le dossier du projet à ouvrir.
# 2. Lancer une première fois « claude remote-control » à la main dans ce
#    dossier pour répondre « oui » à « Trust this directory? ».
# 3. Si « claude » est introuvable, mettre son chemin complet
#    (souvent "$env:USERPROFILE\.local\bin\claude.exe").

Set-Location "C:\chemin\vers\ton-projet"

while ($true) {
    claude remote-control --name "PC-maison"
    Start-Sleep -Seconds 30   # petite pause avant de relancer
}
