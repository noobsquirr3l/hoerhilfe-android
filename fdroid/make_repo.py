"""Macht aus dem fertigen APK eine F-Droid-Quelle mit Startseite, bereit für GitHub Pages.

Aufruf: python make_repo.py <APK> <Adresse der Pages-Seite> <Ausgabeordner>
Braucht fdroidserver und apksigner sowie den Schlüsselordner neben dem Repo (siehe README).
"""
import base64
import html
import io
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

import qrcode
from fdroidserver import common

HERE = Path(__file__).resolve().parent
KEY_FOLDER = HERE.parent.parent / "hoerhilfe-android-schluessel"
APP_ID = "io.github.noobsquirr3l.hoerhilfe"
NAME = "Tabletop Hearing"
TEXTS = HERE.parent / "fastlane/metadata/android"

CONFIG = """repo_url: {address}
repo_name: {name}
repo_description: Verstärkt Stimmen, dämpft die Umgebung und nimmt die eigene Stimme heraus. Kein Medizinprodukt.
repo_icon: icon.png
archive_older: 0
repo_keyalias: {alias}
keystore: {keystore}
keystorepass: {{env: SIGNING_PASSWORD}}
keypass: {{env: SIGNING_PASSWORD}}
keydname: CN=Hoerhilfe
"""

PAGE = """<!DOCTYPE html>
<html lang="de">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>{name}</title>
<style>
body {{ font: 1.2rem/1.5 system-ui, sans-serif; max-width: 38rem; margin: 0 auto; padding: 1rem; color: #1a1a1a; background: #fff }}
h1 {{ color: #00695c; line-height: 1.2 }}
li {{ margin: 1.2rem 0 }}
a.knopf {{ display: inline-block; padding: .8rem 1.2rem; background: #00695c; color: #fff; text-decoration: none; border-radius: .3rem; font-weight: bold }}
code {{ overflow-wrap: anywhere; font-size: .9rem }}
img {{ width: 14rem; max-width: 100% }}
</style>
</head>
<body>
<h1>{name}</h1>
<p><strong>Kein Hörgerät, aber man versteht sich wieder am Tisch.</strong><br>
<span lang="en">Not a hearing aid, but it helps you hear each other at the table.</span></p>
<p>Verstärkt Stimmen, dämpft die Umgebung und nimmt die eigene Stimme heraus, mit Handy-Mikrofon und Kabel-Kopfhörer. Ab Android 8,
nur 64-Bit-Handys. Version {version}.<br><strong>Kein Medizinprodukt</strong> und kein Ersatz für ein Hörgerät. Bitte leise anfangen.</p>
<ol>
<li>F-Droid installieren, falls es noch fehlt:<br><a class="knopf" href="https://f-droid.org/F-Droid.apk">F-Droid holen</a></li>
<li>Diese Seite auf dem Handy öffnen und antippen:<br><a class="knopf" href="{link}">Quelle hinzufügen</a></li>
<li>In F-Droid „{name}“ suchen und installieren. Neue Versionen meldet F-Droid von selbst.</li>
</ol>
<h2>Vom Computer aus</h2>
<p>Diesen Code in F-Droid scannen: Einstellungen, Paketquellen, Plus.</p>
<p><img alt="QR-Code der F-Droid-Quelle" src="data:image/png;base64,{code}"></p>
<h2>Von Hand</h2>
<p>Adresse: <code>{address}</code></p>
<p>Fingerabdruck: <code>{fingerprint}</code></p>
<p>Nur die App, ohne automatische Updates: <a href="fdroid/repo/{apk}">{apk}</a></p>
</body>
</html>
"""


def read_signing_details():
    lines = (KEY_FOLDER / "signatur.properties").read_text().splitlines()
    return dict(line.split("=", 1) for line in lines if "=" in line)


def add_app(work, apk, app_id, apk_name, texts, details):
    found, code, version = common.get_apk_id(str(apk))
    if found != app_id:
        sys.exit("Unerwartete App: " + found)
    shutil.copytree(texts, work / "metadata" / app_id)
    # In der eigenen Quelle heißen die Texte anders als im Quellcode.
    for old, new in (("short_description.txt", "summary.txt"), ("full_description.txt", "description.txt")):
        for text in list((work / "metadata" / app_id).glob("*/" + old)):
            text.rename(text.with_name(new))
    # Ohne Eintrag unter Builds fehlt „Was ist neu“ in dem Verzeichnis, das neuere F-Droid-Apps lesen.
    builds = f"\nBuilds:\n  - versionName: '{version}'\n    versionCode: {code}\n    commit: v{version}\n"
    (work / "metadata" / (app_id + ".yml")).write_text(details.read_text(encoding="utf-8").rstrip() + "\n" + builds, encoding="utf-8")
    apk_name = apk_name.format(version)
    shutil.copyfile(apk, work / "repo" / apk_name)
    return apk_name, version


def main(apk, pages_url, output):
    signing = read_signing_details()
    address = pages_url.rstrip("/").replace("http://", "https://", 1) + "/fdroid/repo"
    environment = {**os.environ, "SIGNING_PASSWORD": signing["passwort"]}

    # Gearbeitet wird außerhalb der Ausgabe, damit dort nur landet, was öffentlich sein darf.
    with tempfile.TemporaryDirectory() as temporary:
        work = Path(temporary)
        (work / "config.yml").write_text(CONFIG.format(
            address=address, name=NAME, alias=signing["name"], keystore=KEY_FOLDER / signing["datei"]))
        (work / "config.yml").chmod(0o600)
        shutil.copyfile(TEXTS / "de-DE/images/icon.png", work / "icon.png")
        (work / "repo").mkdir()
        apk_name, version = add_app(work, apk, APP_ID, "tabletop-hearing-{}.apk", TEXTS, HERE / "app.yml")
        subprocess.run([sys.executable, "-m", "fdroidserver", "update", "--pretty"], cwd=work, env=environment, check=True)

        output.mkdir(parents=True)
        shutil.copytree(work / "repo", output / "fdroid/repo", ignore=shutil.ignore_patterns("status"))

    certificate = subprocess.run(
        ["keytool", "-exportcert", "-keystore", str(KEY_FOLDER / signing["datei"]), "-alias", signing["name"],
         "-storepass:env", "SIGNING_PASSWORD"], env=environment, check=True, stdout=subprocess.PIPE).stdout
    fingerprint = re.sub(r"\W", "", common.get_cert_fingerprint(certificate)).upper()
    picture = io.BytesIO()
    qrcode.make(address + "?fingerprint=" + fingerprint).save(picture)
    (output / "index.html").write_text(PAGE.format(
        name=html.escape(NAME), version=html.escape(version), address=address, fingerprint=fingerprint, apk=apk_name,
        link="fdroidrepos://" + address.split("://", 1)[1] + "?fingerprint=" + fingerprint,
        code=base64.b64encode(picture.getvalue()).decode()), encoding="utf-8")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(Path(sys.argv[1]).resolve(), sys.argv[2], Path(sys.argv[3]).resolve())
