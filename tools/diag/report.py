"""Зведення помилок і відгуків з телефонів (функція diag) + збої й ANR із Play (Android vitals).

Використання (з кореня репозиторію):
  py -I tools/diag/report.py                 # продакшн: останні 1000 рядків журналу diag + vitals за 14 днів
  py -I tools/diag/report.py -n 3000 --days 30
  py -I tools/diag/report.py --emu <файл>    # локальний сервер: журнал Firebase Emulator Suite
  py -I tools/diag/report.py --full          # повні стеки, а не перші рядки

Дані анонімні: «who» — хеш uid (8 символів), лише щоб бачити, скільки людей зачепило. docs/TESTING.md.
"""
import argparse, collections, json, os, re, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


def lines_prod(n):
    fb = "firebase.cmd" if os.name == "nt" else "firebase"
    r = subprocess.run([fb, "functions:log", "--only", "diag", "-n", str(n)], cwd=ROOT,
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r.returncode != 0:
        print("functions:log:", (r.stderr or r.stdout)[-400:])
    return r.stdout.splitlines()


def parse(lines):
    out = []
    for ln in lines:
        # застосунок шле JSONObject (HashMap) — порядок ключів довільний, тож "diag" не обов'язково перший
        i = ln.find("{")
        if i < 0:
            continue
        try:
            e = json.loads(ln[i:])
        except ValueError:
            continue
        if isinstance(e, dict) and e.get("diag") in ("err", "crash", "fb"):   # без службових записів аудиту
            out.append(e)
    return out


def first_frames(stack, full):
    rows = [r.strip() for r in stack.splitlines() if r.strip()]
    if full:
        return rows
    own = [r for r in rows if "ua.dvoie" in r]
    return (rows[:1] + own[:6]) if own else rows[:6]


def report(entries, full):
    import datetime as dt
    fbs = [e for e in entries if e.get("diag") == "fb"]
    errs = [e for e in entries if e.get("diag") != "fb"]
    groups = collections.OrderedDict()
    for e in sorted(errs, key=lambda e: -e.get("t", 0)):
        key = (e.get("diag"), e.get("where"), re.sub(r"\d{3,}", "N", (e.get("msg") or "").split("\n")[0])[:160])
        groups.setdefault(key, []).append(e)
    t = lambda ms: dt.datetime.fromtimestamp(ms / 1000).strftime("%d.%m %H:%M")
    print(f"== Помилки й падіння: {len(errs)} записів, {len(groups)} різних ==")
    for (kind, where, msg), es in sorted(groups.items(), key=lambda kv: (-len({x.get('who') for x in kv[1]}), -len(kv[1]))):
        people = len({x.get("who") for x in es})
        vers = sorted({str(x.get("vc")) for x in es})
        devs = sorted({x.get("device", "") for x in es})[:3]
        print(f"\n[{kind}] {where}: {msg}")
        print(f"   {len(es)} раз(и), людей: {people}, версії: {','.join(vers)}, останнє: {t(es[0].get('t', 0))}, пристрої: {'; '.join(devs)}")
        for r in first_frames(es[0].get("stack", ""), full):
            print("     " + r[:200])
    print(f"\n== Відгуки: {len(fbs)} ==")
    for e in sorted(fbs, key=lambda e: -e.get("t", 0)):
        print(f"\n[{e.get('where')}] {t(e.get('t', 0))} · {e.get('app')} · {e.get('device')} (sdk {e.get('sdk')}) · {e.get('who')}")
        print("   " + (e.get("text") or "").replace("\n", "\n   "))
        if e.get("stack"):
            print("   (останнє падіння) " + e["stack"].splitlines()[0][:200])


def vitals(days):
    key = os.path.join(ROOT, "android", "play-api.json")
    if not os.path.exists(key):
        print("\n== Play vitals: немає android/play-api.json =="); return
    try:
        import datetime as dt
        import google.auth.transport.requests
        from google.oauth2 import service_account
    except ImportError:
        print("\n== Play vitals: потрібен google-auth (uv pip install google-auth requests) =="); return
    cred = service_account.Credentials.from_service_account_file(key, scopes=["https://www.googleapis.com/auth/playdeveloperreporting"])
    s = google.auth.transport.requests.AuthorizedSession(cred)
    B = "https://playdeveloperreporting.googleapis.com/v1beta1/apps/ua.dvoie.chat"
    end = dt.date.today(); start = end - dt.timedelta(days=days)
    iv = {"interval.startTime.year": start.year, "interval.startTime.month": start.month, "interval.startTime.day": start.day,
          "interval.endTime.year": end.year, "interval.endTime.month": end.month, "interval.endTime.day": end.day}
    r = s.get(f"{B}/errorIssues:search", params={"pageSize": 50, **iv})
    if r.status_code != 200:
        print(f"\n== Play vitals: {r.status_code} {r.text[:300]} =="); return
    issues = r.json().get("errorIssues", [])
    print(f"\n== Play vitals (збої й ANR за {days} дн.): {len(issues)} ==")
    for i in issues:
        print(f"- {i.get('type')} | {i.get('errorReportCount')} звітів | {i.get('distinctUsers')} люд. | {i.get('cause', '')[:160]} | "
              f"{i.get('location', '')[:120]} | версії {i.get('firstAppVersion', {}).get('versionCode')}–{i.get('lastAppVersion', {}).get('versionCode')}")
    if issues:
        r = s.get(f"{B}/errorReports:search", params={"pageSize": 10, **iv})
        for e in r.json().get("errorReports", []) if r.status_code == 200 else []:
            print(f"\n  == {e.get('type')} v{e.get('appVersion', {}).get('versionCode')} {e.get('deviceModel', {}).get('marketingName')} API {e.get('osVersion', {}).get('apiLevel')}")
            print("  " + e.get("reportText", "")[:1200].replace("\n", "\n  "))


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("-n", type=int, default=1000)
    ap.add_argument("--days", type=int, default=14)
    ap.add_argument("--emu")
    ap.add_argument("--full", action="store_true")
    ap.add_argument("--no-vitals", action="store_true")
    a = ap.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")
    lines = open(a.emu, encoding="utf-8", errors="replace").read().splitlines() if a.emu else lines_prod(a.n)
    report(parse(lines), a.full)
    if not a.emu and not a.no_vitals:
        vitals(a.days)
