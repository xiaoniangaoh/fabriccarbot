import json
import re
from pathlib import Path

root = Path(__file__).resolve().parent.parent
lang_dir = root / "src/main/resources/assets/fabriccarbot/lang"
src_dir = root / "src/main/java"

# 1) 收集 Java 源码里用到的所有 key
used = set()
key_pattern = re.compile(r'Lang\.tr[f]?\("([^"]+)"')
for path in src_dir.rglob("*.java"):
    text = path.read_text(encoding="utf-8")
    used.update(key_pattern.findall(text))

# 2) 读取全部语言文件的 key
langs = {}
for path in sorted(lang_dir.glob("*.json")):
    langs[path.name] = set(json.loads(path.read_text(encoding="utf-8")).keys())

print(f"源码使用的 key 总数: {len(used)}")

missing_anywhere = []
for lang, keys in langs.items():
    missing = sorted(used - keys)
    extra = len(keys - used)
    status = "OK" if not missing else "MISSING"
    print(f"  {lang}: {len(keys)} keys, 未定义 {len(missing)}, 未使用 {extra} -> {status}")
    if missing:
        missing_anywhere.append((lang, missing))

if missing_anywhere:
    print("\n缺失明细:")
    for lang, missing in missing_anywhere:
        print(f"  {lang}: {missing}")
    raise SystemExit(1)

# 3) 6 个文件 key 集合必须完全一致
reference = None
for lang, keys in langs.items():
    if reference is None:
        reference = keys
    elif keys != reference:
        print(f"\nkey 集合不一致: {lang} 与基准差 {len(reference ^ keys)} 个")
        raise SystemExit(1)

print("\n全部语言键均已定义且 6 个文件完全一致 ✓")
