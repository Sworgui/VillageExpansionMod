#!/usr/bin/env python3
"""Verificações que não precisam do Minecraft no classpath.

1) import faltando: todo tipo com inicial maiúscula usado no arquivo tem de estar importado,
   declarado no próprio arquivo, no mesmo pacote ou em java.lang.
2) tipo de retorno: 'Alvo x = MinhaClasse.metodo(...)' confere com o retorno declarado do método.
3) número de argumentos nas chamadas 'MinhaClasse.metodo(...)'.
4) lambda usando variável local que é atribuída mais de uma vez (tem de ser efetivamente final).

Uso: python3 tools/check_symbols.py .     (saída 0 = limpo)
"""
import re, sys, os, glob, collections

ROOT = sys.argv[1] if len(sys.argv) > 1 else '.'
FILES = sorted(glob.glob(os.path.join(ROOT, 'src/main/java/**/*.java'), recursive=True))

JAVA_LANG = set('''Object String Integer Long Double Float Boolean Byte Short Character Math System
Thread Runnable Exception RuntimeException IllegalStateException IllegalArgumentException Error
Throwable Comparable Iterable Number StringBuilder CharSequence Class Enum Record Override
Deprecated SuppressWarnings FunctionalInterface SafeVarargs Void Cloneable AutoCloseable
UnsupportedOperationException NullPointerException IndexOutOfBoundsException ArithmeticException
ClassCastException NumberFormatException Process ProcessBuilder Package StackTraceElement'''.split())

def strip_code(s):
    s = re.sub(r'"(\\.|[^"\\])*"', '""', s)
    s = re.sub(r"'(\\.|[^'\\])*'", "''", s)
    # preserva a contagem de linhas: comentário vira as mesmas quebras
    s = re.sub(r'/\*.*?\*/', lambda m: '\n' * m.group(0).count('\n'), s, flags=re.S)
    s = re.sub(r'//[^\n]*', '', s)
    return s

# ---- índice global: pacote -> tipos ----
pkg_types = collections.defaultdict(set)
ALL_DECLS = set()
decl_in_file = {}
ret_types = collections.defaultdict(dict)   # ClasseSimples -> {metodo: tipoRetorno}
arities = collections.defaultdict(lambda: collections.defaultdict(set))  # Classe -> metodo -> {nº args}
for f in FILES:
    raw = open(f).read()
    code = strip_code(raw)
    pkg = re.search(r'package\s+([\w.]+);', code)
    pkg = pkg.group(1) if pkg else ''
    decls = set(re.findall(r'\b(?:class|interface|enum|record|@interface)\s+(\w+)', code))
    pkg_types[pkg] |= decls
    ALL_DECLS.update(decls)
    decl_in_file[f] = (pkg, decls)
    top = os.path.basename(f)[:-5]
    for m in re.finditer(
            r'^\s*(?:public |private |protected )?(?:static )?(?:final )?'
            r'((?:[\w.]+(?:<[^;=()]*?>)?)(?:\[\])?)\s+(\w+)\s*\(([^;{]*)\)\s*\{', code, re.M):
        rt, name = m.group(1).strip(), m.group(2)
        params = m.group(3).strip()
        if name != top and rt not in ('return', 'new', 'else', 'if', 'while', 'for', 'switch', 'case'):
            n = 0 if not params else len(re.split(r',(?![^<>]*>)', params))
            arities[top][name].add(-1 if '...' in params else n)
        if rt in ('return', 'new', 'else', 'if', 'while', 'for', 'switch', 'case', 'record', 'class'):
            continue
        if name == top:
            continue
        if name in ret_types[top] and ret_types[top][name] != rt:
            ret_types[top][name] = None      # sobrecarga ambígua: não checa
        else:
            ret_types[top].setdefault(name, rt)

def method_bodies(code):
    """(corpo, linha inicial) de cada método/construtor, por casamento de chaves."""
    out = []
    for m in re.finditer(r'^[ \t]{4}(?:[\w@<>\[\], .]*?)\b(\w+)\s*\([^;{]*\)\s*(?:throws [\w, .]+)?\{', code, re.M):
        i = code.index('{', m.start())
        depth, k = 0, i
        while k < len(code):
            if code[k] == '{':
                depth += 1
            elif code[k] == '}':
                depth -= 1
                if depth == 0:
                    break
            k += 1
        out.append((code[i:k], code[:i].count('\n') + 1))
    return out


def lambda_spans(body):
    """(texto, deslocamento) de cada lambda: do '->' até o fim da expressão."""
    out = []
    for m in re.finditer(r'->', body):
        # 'case X ->' e 'default ->' de switch não são lambda
        back = body[max(0, m.start() - 220):m.start()]
        cut = max(back.rfind(';'), back.rfind('{'), back.rfind('}'), back.rfind('\n'))
        if re.search(r'\b(case|default)\b', back[cut + 1:]):
            continue
        k = m.end()
        depth = 0
        while k < len(body):
            ch = body[k]
            if ch in '([{':
                depth += 1
            elif ch in ')]}':
                if depth == 0:
                    break
                depth -= 1
            elif ch == ';' and depth == 0:
                break
            k += 1
        out.append((body[m.end():k], m.start()))
    return out


problems = []

for f in FILES:
    raw = open(f).read()
    code = strip_code(raw)
    pkg, decls = decl_in_file[f]
    imports = set()
    wildcards = False
    for m in re.finditer(r'import\s+(?:static\s+)?([\w.]+?)(?:\.(\*))?;', code):
        if m.group(2):
            wildcards = True
        else:
            imports.add(m.group(1).rsplit('.', 1)[-1])
    # genéricos declarados <T>, <K, V>
    tparams = set()
    for m in re.finditer(r'<([A-Z](?:,\s*[A-Z])*)>', code):
        tparams |= {x.strip() for x in m.group(1).split(',')}
    known = imports | decls | pkg_types[pkg] | JAVA_LANG | tparams | ALL_DECLS

    # 1) tipos usados
    used = set()
    used |= set(re.findall(r'(?<![.\w])([A-Z]\w+)\s*\.\s*[A-Za-z_]', code))   # Foo.bar, nunca a.Foo.bar
    used |= set(re.findall(r'\bnew\s+([A-Z]\w+)\s*[(<]', code))              # new Foo(
    used |= set(re.findall(r'(?<![.\w])([A-Z]\w+)\s+\w+\s*=', code))        # Foo x =
    used |= set(re.findall(r'\binstanceof\s+([A-Z]\w+)', code))
    used |= set(re.findall(r'\bimplements\s+([A-Z]\w+)', code))
    used |= set(re.findall(r'\bextends\s+([A-Z]\w+)', code))
    for t in sorted(used):
        if t in known or len(t) <= 1 or re.fullmatch(r'[A-Z0-9_]+', t):
            continue
        if wildcards:
            continue
        problems.append(('IMPORT', f, t))

    # 2) retorno dos meus métodos
    for m in re.finditer(r'(?<![.\w])([A-Z][\w.]*(?:<[^;=()\n]*?>)?)\s+(\w+)\s*=\s*([A-Z]\w+)\.(\w+)\s*\(', code):
        target, _var, cls, meth = (x.strip() for x in m.groups())
        # o que vem depois da chamada: encadeamento ou ternário mudam o tipo final
        tail = code[m.end():]
        depth = 1
        k = 0
        while k < len(tail) and depth > 0:
            if tail[k] == '(':
                depth += 1
            elif tail[k] == ')':
                depth -= 1
            k += 1
        after = tail[k:k + 4].lstrip()
        if after[:1] in ('.', '?'):
            continue
        if cls not in ret_types or meth not in ret_types[cls]:
            continue
        rt = ret_types[cls][meth]
        if rt is None:
            continue
        def norm(t):
            t = re.sub(r'\s+', '', t)
            t = re.sub(r'\b[\w.]+\.(\w+)', r'\1', t)   # a.b.C -> C, mesmo dentro de <>
            return t
        a, b = norm(target), norm(rt)
        if a == b or b == 'var':
            continue
        # tolerância: List vs ArrayList, tipos qualificados
        if a.split('<')[0] in ('var',) or b.endswith(a) or a.endswith(b):
            continue
        line = code[:m.start()].count('\n') + 1
        problems.append(('RETORNO', f'{f}:{line}', f'{target} = {cls}.{meth}(...) devolve {rt}'))

    # 3) nº de argumentos nas chamadas aos meus próprios métodos estáticos
    for m in re.finditer(r'(?<![.\w])([A-Z]\w+)\.(\w+)\s*\(', code):
        cls, meth = m.group(1), m.group(2)
        if cls not in arities or meth not in arities[cls] or cls == os.path.basename(f)[:-5]:
            continue
        known_n = arities[cls][meth]
        if -1 in known_n:
            continue
        # '<' e '>' só contam como genérico ('Map<K, V>'), nunca como comparação ('f.length > 2'):
        # tratá-los sempre como parênteses faz a varredura parar no meio de um argumento.
        depth, gen, k, args, cur = 1, 0, m.end(), [], ''
        while k < len(code) and depth > 0:
            ch = code[k]
            if ch in '([{':
                depth += 1
            elif ch in ')]}':
                depth -= 1
                if depth == 0:
                    break
            elif ch == '<' and k > 0 and (code[k - 1].isalnum() or code[k - 1] == '>') \
                    and k + 1 < len(code) and (code[k + 1].isupper() or code[k + 1] in '?>'):
                gen += 1
            elif ch == '>' and gen > 0:
                gen -= 1
            if ch == ',' and depth == 1 and gen == 0:
                args.append(cur)
                cur = ''
            else:
                cur += ch
            k += 1
        if cur.strip():
            args.append(cur)
        if '->' in ''.join(args):
            continue
        n = len(args)
        if n not in known_n:
            line = code[:m.start()].count('\n') + 1
            problems.append(('ARGS', f'{f}:{line}',
                             f'{cls}.{meth}({n} args) mas declarado com {sorted(known_n)}'))

    # 4) lambda usando local não efetivamente final
    for mb in method_bodies(code):
        body, base_line = mb
        # locais: 'Tipo nome = ...' / 'Tipo nome;'
        locals_ = {}
        for d in re.finditer(r'(?<![.\w])(?:final\s+)?([A-Z]\w*(?:<[^;=()\n]*?>)?|int|long|double|float|boolean|char|byte|short)'
                             r'\s+(\w+)\s*(=|;)', body):
            if d.group(1) == 'return':
                continue
            locals_[d.group(2)] = 1 if d.group(3) == '=' else 0
        if not locals_:
            continue
        for name in list(locals_):
            # atribuições posteriores: nome = (não ==, não >=, <=, !=, +=…)
            extra = len(re.findall(r'(?<![.\w=!<>+\-*/%&|^])' + re.escape(name) + r'\s*=(?!=)', body))
            compound = len(re.findall(re.escape(name) + r'\s*(?:\+\+|--|[+\-*/%&|^]=)', body))
            locals_[name] = extra + compound
        mutated = {n for n, c in locals_.items() if c >= 2}
        if not mutated:
            continue
        for lam in lambda_spans(body):
            text, off = lam
            inner = set(re.findall(r'(?<![.\w])(?:[A-Z]\w*(?:<[^;=()\n]*?>)?|int|long|double|float|boolean|char|byte|short)'
                                   r'\s+(\w+)\s*(?:=|;|:)', text))
            for n in mutated:
                if n in inner:
                    continue        # declarado dentro da própria lambda
                if re.search(r'(?<![.\w])' + re.escape(n) + r'\s*=(?!=)', body[:off]) is None \
                        and re.search(r'(?<![.\w])' + re.escape(n) + r'\b', body[:off]) is None:
                    continue        # nem existe antes da lambda
                if re.search(r'(?<![.\w])' + re.escape(n) + r'(?![\w])', text):
                    line = base_line + body[:off].count('\n')
                    problems.append(('LAMBDA', f'{f}:{line}',
                                     f"lambda usa '{n}', que recebe {locals_[n]} atribuições"))

imp = [p for p in problems if p[0] == 'IMPORT']
ret = [p for p in problems if p[0] == 'RETORNO']
print(f'--- imports suspeitos: {len(imp)}')
for _, f, t in imp:
    print(f'  {f.split("villageexpansion/")[-1]}: {t}')
print(f'--- retornos divergentes: {len(ret)}')
for _, f, t in ret:
    print(f'  {f.split("villageexpansion/")[-1]}: {t}')
arg = [p for p in problems if p[0] == 'ARGS']
print(f'--- nº de argumentos divergente: {len(arg)}')
for _, f, t in arg:
    print(f'  {f.split("villageexpansion/")[-1]}: {t}')
lam = [p for p in problems if p[0] == 'LAMBDA']
print(f'--- lambda com local não final: {len(lam)}')
for _, f, t in lam:
    print(f'  {f.split("villageexpansion/")[-1]}: {t}')
sys.exit(1 if problems else 0)
