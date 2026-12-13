"""Що зараз у Google Play: тексти сторінки й версії в треках (docs/PLAY.md). Нічого не змінює: тимчасовий edit видаляється.
Запуск: uv run --with google-auth --with requests python -X utf8 tools/diag/play_state.py"""
import pathlib
from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

KEY = pathlib.Path(__file__).resolve().parents[2] / "android" / "play-api.json"
BASE = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/ua.dvoie.chat/edits"

s = AuthorizedSession(service_account.Credentials.from_service_account_file(
    str(KEY), scopes=["https://www.googleapis.com/auth/androidpublisher"]))
r = s.post(BASE, json={})
r.raise_for_status()
edit = f"{BASE}/{r.json()['id']}"
try:
    for l in s.get(f"{edit}/listings").json().get("listings", []):
        print(f"{l['language']}: {l['title']} | {l['shortDescription']} | повний опис {len(l['fullDescription'])} знаків")
    for t in s.get(f"{edit}/tracks").json().get("tracks", []):
        rel = ", ".join(f"{x.get('name')} {x.get('versionCodes', [])} {x.get('status')}" for x in t.get("releases", []))
        print(f"трек {t['track']}: {rel or '—'}")
finally:
    s.delete(edit)
