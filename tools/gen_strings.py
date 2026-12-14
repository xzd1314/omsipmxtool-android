#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
gen_strings.py —— 把自家源码里的字符串字面量搬进 native 表，并把源码替换成 S.get(N)

用法：
  python3 gen_strings.py --src app/src/main/java --out app/src/main/cpp/shield_strings.h            # 只出报告
  python3 gen_strings.py --src app/src/main/java --out app/src/main/cpp/shield_strings.h --apply    # 真替换（自动备份 .bak）

规则（故意保守，宁可漏也不弄坏编译）：
  - 只处理 .kt / .java，跳过 R.java、BuildConfig、生成的类
  - 跳过含反斜杠的转义字面量（\\n / %d 之类）→ 进 report，人工处理
  - 跳过 const / 注解 / when 分支 / case / import / package 行
  - 同一内容只入表一次，多个调用点共用一个 id
"""

import argparse
import hashlib
import os
import random
import re
import sys

LIT = re.compile(r'"((?:[^"\\]|\\.)*)"')
SKIP_LINE = re.compile(r'\bconst\b|^\s*@|^\s*import\b|^\s*package\b|\bwhen\s*\(|^\s*case\b|^\s*//')
SKIP_FILE = re.compile(r'(^|/)(R\.java|R\.kt|BuildConfig\.(java|kt)|Native\.kt|S\.kt)$')

KEY = 0xB7          # 表密钥；改这个值就会换一张表，记得两边一起改


def is_candidate(content: str) -> bool:
    if len(content) < 3:
        return False
    if '\\' in content:
        return False
    if '$' in content:          # Kotlin 模板串，替换会丢插值
        return False
    if content.strip() == '':
        return False
    return True


def collect(paths):
    table = {}          # content -> id
    report = {'skip_escape': [], 'used': 0}
    files = []
    for root in paths:
        for dirpath, _, names in os.walk(root):
            for n in names:
                if not n.endswith(('.kt', '.java')):
                    continue
                fp = os.path.join(dirpath, n)
                if SKIP_FILE.search(fp):
                    continue
                files.append(fp)
    return files, table, report


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--src', action='append', required=True, help='源码目录，可多次指定')
    ap.add_argument('--out', required=True, help='生成的 shield_strings.h')
    ap.add_argument('--apply', action='store_true', help='就地替换源码（会生成 .bak）')
    args = ap.parse_args()

    files, table, report = [], {}, {'skip_escape': []}
    for root in args.src:
        for dirpath, _, names in os.walk(root):
            for n in names:
                if n.endswith(('.kt', '.java')):
                    fp = os.path.join(dirpath, n)
                    if not SKIP_FILE.search(fp):
                        files.append(fp)

    order = list(range(101, 101 + 4000))
    random.seed(20261214)
    random.shuffle(order)

    changed = 0
    for fp in files:
        with open(fp, encoding='utf-8') as f:
            src = f.read()
        lines = src.split('\n')
        out_lines = []
        touched = False
        for line in lines:
            if SKIP_LINE.search(line):
                out_lines.append(line)
                continue

            def repl(m):
                nonlocal touched
                content = m.group(1)
                if not is_candidate(content):
                    if '\\' in content and len(content) >= 3:
                        report['skip_escape'].append((fp, content))
                    return m.group(0)
                if content not in table:
                    table[content] = order[len(table)]
                touched = True
                return 'S.get(%d)' % table[content]

            new_line = LIT.sub(repl, line)
            out_lines.append(new_line)

        if touched:
            add_import = 'package top.xzd1314.omsimod.core' not in src
            if args.apply:
                with open(fp + '.bak', 'w', encoding='utf-8') as f:
                    f.write(src)
                body = '\n'.join(out_lines)
                if add_import and 'import top.xzd1314.omsimod.core.S' not in body:
                    lines2 = body.split('\n')
                    for i, ln in enumerate(lines2):
                        if ln.startswith('package '):
                            lines2.insert(i + 1, '\nimport top.xzd1314.omsimod.core.S')
                            break
                    body = '\n'.join(lines2)
                with open(fp, 'w', encoding='utf-8') as f:
                    f.write(body)
            changed += 1

    # ---------- 生成头文件 ----------
    blob, offs, lens = bytearray(), [], []
    items = sorted(table.items(), key=lambda kv: kv[1])
    for content, idx in items:
        raw = content.encode('utf-8')
        offs.append(len(blob))
        lens.append(len(raw))
        for i, b in enumerate(raw):
            blob.append(b ^ ((KEY + i * 31) & 0xFF))

    os.makedirs(os.path.dirname(args.out) or '.', exist_ok=True)
    with open(args.out, 'w', encoding='utf-8') as f:
        f.write('// 由 gen_strings.py 生成，不要手改\n#pragma once\n#include <cstdint>\n\n')
        f.write('static const uint8_t k_str_key = 0x%02X;\n' % KEY)
        f.write('static const int k_str_count = %d;\n' % len(items))
        f.write('static const uint8_t k_str_blob[] = {\n')
        for i in range(0, len(blob), 20):
            f.write(','.join('0x%02x' % b for b in blob[i:i + 20]) + ',\n')
        f.write('};\n')
        f.write('static const uint32_t k_str_off[] = {%s};\n' % ','.join(str(o) for o in offs))
        f.write('static const uint16_t k_str_len[] = {%s};\n' % ','.join(str(l) for l in lens))

        def sid(text):
            return table.get(text, 0)
        f.write('static const int k_sid_newline = %d;\n' % sid('\n'))
        f.write('static const int k_sid_walk = %d;\n' % sid('[walk_param]'))
        f.write('static const int k_sid_matl = %d;\n' % sid('[matl]'))

    print('文件数 %d，已改 %d，入表 %d 条' % (len(files), changed, len(items)))
    if report['skip_escape']:
        print('\n以下 %d 条含转义，未处理，请手动搬：' % len(report['skip_escape']))
        for fp, c in report['skip_escape'][:40]:
            print('  %s :: "%s"' % (os.path.relpath(fp), c))


if __name__ == '__main__':
    main()