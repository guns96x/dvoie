"""Порівняння телефонів після хаосу (chaos.sh). py -I chaos_cmp.py <тека> <хто> <хто> [хто] [--leave третій]
Мірило: той самий набір повідомлень, кожне рівно раз, порядок, тексти, реакції, файли й статуси однакові, нічого не висить."""
import json, os, sys
a = sys.argv[1:]; leaver = None
if '--leave' in a: i = a.index('--leave'); leaver = a[i + 1]; del a[i:i + 2]
d, who = a[0], a[1:]
bad = []
def load(w, n):
    try: return open(os.path.join(d, f'{w}.{n}'), encoding='utf8').read()
    except OSError: return ''
D, L = {}, {}
for w in who:
    try: D[w] = json.loads(load(w, 'json'))
    except ValueError: print(f'[{w}] знімка ще немає'); sys.exit(1)
    L[w] = [json.loads(x) for x in load(w, 'ledger').splitlines() if x.startswith('{') and x.endswith('}')]
R = {w: {r['id']: r for r in D[w]['rows']} for w in who}
names = {D[w]['me']: w for w in who}
show = lambda r: f"{names.get(r['by'], r['by'][:5])}:{r['type']} «{r['text']}»"
# хто виходив: чого не бачив, поки його не було, — не вада; рахуємо лише те, що він має, і все після повернення
back = 0
if leaver:
    left = [int(x['x']) for x in L[leaver] if x['k'] == 'leave']
    ret = [int(x['x']) for x in L[leaver] if x['k'] == 'back']
    if left: back = ret[-1] if ret else 1 << 60
knew = {x['id'] for w in who for x in L[w] if x['k'] == 'text' and x.get('m')}   # писали, коли вже знали, що третій у групі
for w in who:
    j = D[w]
    if not j['active']: bad.append(f'[{w}] не в чаті')
    for k, t in (('inbox', 'конвертів лишилось на сервері'), ('dying', 'недостертих'), ('held', 'утриманих'), ('unsent', 'не надіслано')):
        if j[k] and not (w == leaver and k == 'unsent'): bad.append(f'[{w}] {t}: {j[k]}')
    seen = {}
    for r in j['rows']:
        if r['type'] == 'text':
            if r['text'] in seen: bad.append(f'[{w}] двічі: {show(r)}')
            seen[r['text']] = 1
        if r['dl'] or r['file'] == 'немає': bad.append(f"[{w}] файл не завантажено: {show(r)} dl={r['dl']} {r['id'][:6]}")
        if r['mine'] and len(who) == 2 and r['st'] != 3: bad.append(f"[{w}] статус {r['st']} замість «прочитано»: {show(r)}")
        if 'розшифрувати' in r['text']: bad.append(f"[{w}] не розшифровано {r['id'][:6]}")
    gone = {x['id'] for x in L[w] if x['k'] == 'del'}
    for x in L[w]:
        if x['k'] == 'text' and x['id'] not in R[w] and x['id'] not in gone: bad.append(f"[{w}] загублено своє: {x['x']}")
    for i in gone & set(R[w]): bad.append(f"[{w}] видалене лишилось у себе: {show(R[w][i])}")
for n, x in enumerate(who):
    for y in who[n + 1:]:
        for i in sorted(set(R[x]) ^ set(R[y]), key=lambda i: (R[x].get(i) or R[y][i])['ts']):
            r = R[x].get(i) or R[y][i]
            miss = y if i in R[x] else x
            if leaver in (x, y) and (r['ts'] < back + 1000 or miss == leaver and i not in knew): continue   # не бачив, поки його не було, — або не бачив, що це видалили
            bad.append(f'[{miss}] немає, а в {x if miss == y else y} є: {show(r)} {i[:6]} ts={r["ts"]}')
        for i in set(R[x]) & set(R[y]):
            p, q = R[x][i], R[y][i]
            old = leaver in (x, y) and p['ts'] < back + 1000   # правки й реакції, поки його не було, до нього не йшли
            for k, t in (('by', 'автор'), ('type', 'тип'), ('ts', 'час'), ('re', 'відповідь'), ('file', 'файл'), ('text', 'текст'), ('edited', 'позначка «змінено»'), ('rx', 'реакції')):
                if p[k] != q[k] and not (old and k in ('text', 'edited', 'rx')): bad.append(f'[{x}/{y}] {t}: «{p[k]}» / «{q[k]}» на {show(p)} {i[:6]}')
        c = [i for i in R[x] if i in R[y]]; e = [i for i in R[y] if i in R[x]]
        if c != e: bad.append(f'[{x}/{y}] порядок різний ({sum(1 for m, o in zip(c, e) if m != o)} місць)')
    if D[x]['members'] != D[who[0]]['members']: bad.append(f"[{x}] склад групи: {D[x]['members']} / {D[who[0]]['members']}")
for b in bad[:40]: print('  FAIL', b)
if len(bad) > 40: print(f'  … і ще {len(bad) - 40}')
print(f"  повідомлень: {', '.join(f'{w} {len(R[w])}' for w in who)}; розбіжностей: {len(bad)}")
sys.exit(1 if bad else 0)
