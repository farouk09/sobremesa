"""Construit les fichiers d'apprentissage de l'application à partir de sources libres.

  python3 tools/build_dico.py DOSSIER app/src/main/assets

DOSSIER contient :
  fr_es.jsonl  Wiktionnaire français, mots espagnols (kaikki.org), CC BY-SA 4.0
  spa          UniMorph espagnol, CC BY-SA 3.0
  es_50k.txt   hermitdave/FrequencyWords 2018 (sous-titres), CC BY-SA 4.0
  en/*.jsonl   Wiktionnaire anglais (kaikki.org), verbes absents d'UniMorph, CC BY-SA 4.0
tools/corrections.tsv complète et corrige à la main les mots les plus fréquents.
"""
import glob, json, os, re, sys
from collections import defaultdict

SRC, OUT = sys.argv[1:3]
POS = {'noun': 'n', 'verb': 'v', 'adj': 'a', 'adv': 'd', 'intj': 'i', 'prep': 'x', 'conj': 'x', 'pron': 'x', 'det': 'x', 'article': 'x'}
freq = {}
for l in open(f'{SRC}/es_50k.txt', encoding='utf8'):
    w, c = l.split(); freq[w] = int(c)

def clean(g):
    g = re.sub(r'\\.*?\\', '', g)
    if g.count(')') == g.count('(') + 1: g = g.replace(')', '', 1) if g.index(')') < (g + '(').index('(') else g
    if re.search(r'^ou |\^\(|→|\\|^\s*[:+]|vulve|pénis|gland du|tailler une pipe|\bpute\b|relation sexuelle', g) or g.count('(') != g.count(')'): return None
    g = re.sub(r'^\s*(\([^)]*\)\s*)+', '', g)
    if re.search(r'manquant|compléter|Variante|acceptations|orthograph|lettre|quel que soit son genre|note d’usage|^\W*$|\w+ : ', g): return None
    if len(g) > 45: g = re.sub(r'\s*\([^)]*\)', '', g)
    if len(g) > 45: g = re.split(r'[.;:]| — ', g)[0]
    if len(g) > 45: g = ', '.join(g.split(', ')[:2])
    if len(g) > 45: g = g.split(', ')[0]
    g = g.strip(' .,;')
    if not g or len(g) > 45: return None
    return g[0].lower() + g[1:]

glosses, entry_gender = {}, {}
for l in open(f'{SRC}/fr_es.jsonl', encoding='utf8'):
    d = json.loads(l); p = POS.get(d.get('pos')); w = d['word']
    if not p or ' ' in w or w != w.lower() or (w, p) in glosses: continue
    out = []
    for s in d['senses']:
        if s.get('form_of') or not s.get('glosses'): continue
        if set(s.get('tags', [])) & {'vulgar', 'obsolete', 'archaic', 'dated', 'slang', 'offensive', 'pejorative'}: continue
        raw = s['glosses'][-1]
        if re.match(r'(Première|Deuxième|Troisième|Féminin|Masculin|Pluriel|Participe|Gérondif|Infinitif)\b.* d', raw): continue
        g = clean(raw)
        if g and g not in out: out.append(g)
    if out:
        glosses[w, p] = out[:2]
        t = set(d.get('tags', []))
        entry_gender[w, p] = 'f' if 'feminine' in t and 'masculine' not in t else 'm' if 'masculine' in t and 'feminine' not in t else ''

# Corrections : mot, nature, genre, sens. Un sens « - » retire l'entrée.
gender, corrected = {}, set()
for l in open(os.path.join(os.path.dirname(__file__), 'corrections.tsv'), encoding='utf8'):
    if not l.strip() or l.startswith('#'): continue
    w, p, g, fr = l.rstrip('\n').split('\t')
    if fr == '-': glosses.pop((w, p), None); corrected.discard((w, p)); continue
    glosses[w, p] = fr.split('; '); corrected.add((w, p))
    if g: gender[w] = g
morph = {}

TENSES = [('IND;PRS', 'p'), ('IND;PST;PFV', 's'), ('IND;PST;IPFV', 'i'), ('IND;FUT', 'f'), ('SBJV;PRS', 'j'),
          ('COND', 'c'), ('SBJV;PST;LGSPEC1', 'k')]
PERSONS = ['1;SG', '2;SG;INFM', '3;SG', '1;PL', '2;PL', '3;PL']
cells = {f'V;{t};{p}': (c, i) for t, c in TENSES for i, p in enumerate(PERSONS)}
conj = defaultdict(lambda: defaultdict(list)); forms = defaultdict(set)
for l in open(f'{SRC}/spa', encoding='utf8'):
    x = l.rstrip('\n').split('\t')
    if len(x) != 3: continue
    lemma, form, tag = x
    if ' ' in form: continue
    if tag in cells and (lemma, 'v') in glosses: conj[lemma][cells[tag]].append(form)
    elif tag.startswith('V;') and (lemma, 'v') in glosses:
        if tag == 'V;NFIN': forms[form].add((lemma, 'v', 'inf'))
        elif tag == 'V;V.CVB;PRS': forms[form].add((lemma, 'v', 'ger'))
        elif tag.startswith('V;V.PTCP;PST'): forms[form].add((lemma, 'v', 'par'))
        elif re.fullmatch(r'V;POS;IMP;2;(SG;INFM|PL|PL;INFM)', tag) and not re.search(r'[áéí]$', form): forms[form].add((lemma, 'v', 'imp'))
    elif tag.startswith('N;') and (lemma, 'n') in glosses:
        forms[form].add((lemma, 'n', 'pl' if tag.endswith('PL') else ''))
        if tag.endswith('SG') and lemma == form: morph[lemma] = 'm' if 'MASC' in tag else 'f'
    elif tag.startswith('ADJ') and (lemma, 'a') in glosses: forms[form].add((lemma, 'a', ''))

# Verbs that UniMorph lacks, some of them very common: tener, venir, poner.
for path in glob.glob(f'{SRC}/en/*.jsonl'):
    lemma = os.path.basename(path)[:-6]
    if (lemma, 'v') not in glosses or len(conj.get(lemma, {})) >= 42: continue
    entry = next((e for e in map(json.loads, open(path, encoding='utf8')) if e['pos'] == 'verb' and len(e.get('forms', [])) > 100), None)
    if not entry: continue
    conj.pop(lemma, None); forms[lemma].add((lemma, 'v', 'inf'))
    for x in entry['forms']:
        t, f = set(x.get('tags', [])), x['form']
        if ' ' in f or t & {'vos-form', 'negative', 'imperfect-se'} or 'formal' in t: continue
        if t == {'gerund'}: forms[f].add((lemma, 'v', 'ger')); continue
        if 'participle' in t: forms[f].add((lemma, 'v', 'par')); continue
        if 'imperative' in t:
            if 'second-person' in t: forms[f].add((lemma, 'v', 'imp'))
            continue
        k = ('p' if 'present' in t else 's' if 'preterite' in t else 'i' if 'imperfect' in t else 'f' if 'future' in t else '') if 'indicative' in t else \
            ('j' if 'present' in t else 'k' if 'imperfect' in t else '') if 'subjunctive' in t else 'c' if 'conditional' in t else ''
        if k == '' and 'conditional' in t: k = 'c'
        n = next((i for i, q in enumerate(['first-person', 'second-person', 'third-person']) if q in t), None)
        if k and n is not None: conj[lemma][k, n + (3 if 'plural' in t else 0)].append(f)

def tu(options):
    """UniMorph lists « tú » and Argentinian « vos » forms together; keep the Spanish one."""
    plain = [f for f in options if not re.search(r'[áéí]s$', f)]
    return (plain or options)[0]

table = {}
for lemma, c in conj.items():
    if len(c) < 36: continue
    rows = {}
    for (t, i), opts in c.items(): rows.setdefault(t, [''] * 6)[i] = tu(opts) if i == 1 else opts[0]
    table[lemma] = rows
    for t, r in rows.items():
        for i, f in enumerate(r): forms[f].add((lemma, 'v', f'{t}{i}'))
for (w, p) in glosses: 
    if p in 'ndaix': forms[w].add((w, p, ''))

# « hermana » is the sister, not « brother, feminine »; « abuelos » comes from abuelo, not from abuela.
for f, r in forms.items():
    nouns = {l for l, p, _ in r if p == 'n'}
    own = nouns & {f} or nouns & {f[:-1], f[:-2]} if f.endswith('s') else nouns & {f}
    if own: forms[f] = {x for x in r if x[1] != 'n' or x[0] in own}

# A form such as « para » or « casa » belongs to several words. Share its count between them in
# proportion to how common each word is through its own forms, and repeat until it settles.
owners = {f: sorted({(l, p) for l, p, _ in r}) for f, r in forms.items() if f in freq}
score = {k: 1.0 for o in owners.values() for k in o}
for _ in range(12):
    new = defaultdict(float)
    for f, o in owners.items():
        # The dictionary form counts double: « nada » is first of all « nada ».
        w = [score[k] * (3 if k[0] == f else 1) for k in o]; t = sum(w)
        for k, x in zip(o, w): new[k] += freq[f] * x / t
    score = {k: new[k] + 1 for k in score}
score.update({k: 1.0 for k in corrected if k not in score})
ranked = [k for k in sorted(score, key=lambda k: -score[k]) if score[k] >= 300 or k in corrected][:12000]
keep = {k: i for i, k in enumerate(ranked)}
lost = corrected - set(keep)
if lost: sys.exit(f'Corrections perdues : {sorted(lost)}')

# Said in the plural: « las vacaciones ». Written with a capital letter.
PLURAL = set('padres ganas vacaciones gafas tareas matemáticas afueras cosquillas entrañas tinieblas preparativos antepasados escombros vaqueros callos lentes anteojos prismáticos binoculares heces paperas altibajos testículos gracias'.split())
with open(f'{OUT}/dico.tsv', 'w', encoding='utf8') as o:
    for (w, p), r in keep.items():
        g = (gender.get(w) or entry_gender.get((w, p)) or morph.get(w, '')) if p == 'n' else ''
        if p == 'n' and w in PLURAL: g = g.upper()
        o.write(f"{w}\t{p}\t{g}\t{'; '.join(glosses[w, p])}\t{score[w, p]:.0f}\n")
n = 0
with open(f'{OUT}/formes.tsv', 'w', encoding='utf8') as o:
    for f in sorted(forms):
        r = sorted({(keep[l, p], t) for l, p, t in forms[f] if (l, p) in keep})
        if r and (f in freq or any(score[ranked[i]] >= 3000 for i, _ in r)): o.write(f + '\t' + ' '.join(f'{a}:{t}' for a, t in r) + '\n'); n += 1
with open(f'{OUT}/verbes.tsv', 'w', encoding='utf8') as o:
    v = sorted(l for l in table if (l, 'v') in keep)
    for l in v: o.write(l + '\t' + '\t'.join(','.join(table[l].get(t, [''] * 6)) for _, t in TENSES) + '\n')
print(len(keep), 'mots,', n, 'formes,', len(v), 'verbes')
for w, p in ranked:
    if p == 'n' and w not in gender and entry_gender.get((w, p)) and morph.get(w) and entry_gender[w, p] != morph[w]:
        print('genre à vérifier :', w, entry_gender[w, p], morph[w], glosses[w, p])
