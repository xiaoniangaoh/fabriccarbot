"""校验 CarbotCommand.java 使用的翻译 key 与语言文件的一致性（key 存在 + %s 占位符数量匹配）。"""
import json, re, sys, os, io

sys.stdout = io.TextIOWrapper(sys.stdout.buffer, encoding="utf-8", errors="replace")

ROOT = r"F:\sand\fabriccarbot"
JAVA = os.path.join(ROOT, "src/main/java/com/example/fabriccarbot/command/CarbotCommand.java")
LANG_DIR = os.path.join(ROOT, "src/main/resources/assets/fabriccarbot/lang")

src = open(JAVA, encoding="utf-8").read()

# 收集 trf("key", args...) 调用
calls = {}  # key -> arg count (None = 无参)
for m in re.finditer(r'\btrf\(\s*"([^"]+)"((?:\s*,[^;()]*?)*)\)', src, re.S):
    key = m.group(1)
    args = m.group(2).strip()
    if args.startswith(","):
        # 粗略计数顶层逗号
        depth = 0
        n = 1
        for ch in args[1:]:
            if ch in "([{":
                depth += 1
            elif ch in ")]}":
                depth -= 1
            elif ch == "," and depth == 0:
                n += 1
        calls[key] = n
    else:
        calls.setdefault(key, 0)

# tr("key") 单参调用
for m in re.finditer(r'\btr\(\s*"([^"]+)"\s*\)', src):
    calls.setdefault(m.group(1), 0)

# btnTr 的第一个参数是 label key
for m in re.finditer(r'\bbtnTr\(\s*"([^"]+)"', src):
    calls.setdefault(m.group(1), 0)

langs = {}
for f in sorted(os.listdir(LANG_DIR)):
    if f.endswith(".json"):
        langs[f] = json.load(open(os.path.join(LANG_DIR, f), encoding="utf-8"))

base = langs["en_us.json"]

def ph_count(s):
    # %s, %d, %.1f 等
    return len(re.findall(r'%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]', s))

problems = []
for key, n in sorted(calls.items()):
    if key not in base:
        problems.append(f"代码使用了 key 但 en_us 缺失: {key}")
        continue
    cnt = ph_count(base[key])
    if cnt != n:
        problems.append(f"占位符数量不符 {key}: 代码传 {n} 个, 模板有 {cnt} 个 -> {base[key]!r}")

for f, d in langs.items():
    missing = set(base) - set(d)
    extra = set(d) - set(base)
    if missing:
        problems.append(f"{f} 缺少 key: {sorted(missing)}")
    if extra:
        problems.append(f"{f} 多余 key: {sorted(extra)}")
    for k in set(base) & set(d):
        if ph_count(base[k]) != ph_count(d[k]):
            problems.append(f"{f} 占位符数量与 en_us 不一致: {k} en={ph_count(base[k])} {f}={ph_count(d[k])}")

print(f"代码使用的 key 数: {len(calls)}")
print(f"语言文件: {', '.join(f'{k}({len(v)})' for k,v in langs.items())}")
if problems:
    print("\n问题:")
    for p in problems:
        print(" -", p)
    sys.exit(1)
print("\n全部一致 ✓")
