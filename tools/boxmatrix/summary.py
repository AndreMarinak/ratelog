#!/usr/bin/env python3
"""Summary table of a box matrix run (tools/boxmatrix/box-side.sh, docs/testing.md "Full matrix on the Linux box").

  summary.py <run dir>         the table: per job PASS / FAIL, steps passed / total, wall time, failing steps; exit 1 on any failure
  summary.py --one <job dir>   one line for a finished job (progress output)

Steps are the `[label] OK ...` / `[label] FAIL ...` lines every runner prints (run.js, webkit-taps.js, the gates), plus bare
`FAIL ...` lines (setup failures, timeouts).
"""
import os
import re
import sys

STEP = re.compile(r'^\[([^\]]+)\] (OK|FAIL)\b\s*(.*)$')
BARE_FAIL = re.compile(r'^FAIL\b\s*(.*)$')


def mmss(s):
    s = int(s)
    return f'{s // 60}m{s % 60:02d}s'


def step_name(rest):
    # "bookmark in place: timeout ..." / "tap ☰ opens (detail)" -> the name only
    rest = re.split(r':\s| \(| \[retried', rest, maxsplit=1)[0]
    return rest.strip()[:90]


def job(dirname):
    name = os.path.basename(dirname.rstrip('/'))
    res = {'name': name, 'ok': 0, 'fail': 0, 'fails': [], 'wall': 0, 'rc': None, 'done': False, 'retried': 0}
    try:
        rc, start, end = open(os.path.join(dirname, 'result')).read().strip().split('|')
        res['done'] = True
        res['rc'] = int(rc) if rc.lstrip('-').isdigit() else 1
        res['wall'] = int(end) - int(start) if start.isdigit() and end.isdigit() else 0
    except (OSError, ValueError):
        pass
    try:
        lines = open(os.path.join(dirname, 'test.log'), encoding='utf-8', errors='replace').read().splitlines()
    except OSError:
        lines = []
    for line in lines:
        m = STEP.match(line)
        if m:
            if m.group(2) == 'OK':
                res['ok'] += 1
                if '[retried' in line:
                    res['retried'] += 1
            else:
                res['fail'] += 1
                res['fails'].append(f'{m.group(1)}: {step_name(m.group(3))}')
            continue
        m = BARE_FAIL.match(line)
        if m:
            res['fail'] += 1
            res['fails'].append(step_name(m.group(1)) or line[:90])
    res['passed'] = res['done'] and res['rc'] == 0 and res['fail'] == 0
    return res


def one_line(r):
    status = 'PASS' if r['passed'] else ('FAIL' if r['done'] else 'RUNNING')
    extra = f", exit {r['rc']}" if r['done'] and r['rc'] not in (0, None) and not r['fail'] else ''
    return f"{status} {r['ok']}/{r['ok'] + r['fail']} steps in {mmss(r['wall'])}{extra}"


def main(argv):
    if len(argv) == 3 and argv[1] == '--one':
        print(one_line(job(argv[2])))
        return 0
    run = argv[1]
    jobs_dir = os.path.join(run, 'jobs')
    names = sorted(os.listdir(jobs_dir)) if os.path.isdir(jobs_dir) else []
    order = ['chrome-1440', 'chrome-1728', 'chrome-1536', 'webkit-375', 'webkit-390', 'webkit-430', 'taps', 'gates']
    names.sort(key=lambda n: (order.index(n) if n in order else 99, n))
    rows = [job(os.path.join(jobs_dir, n)) for n in names]
    out = []
    try:
        _, brc, bs, tests = open(os.path.join(run, 'build.result')).read().strip().split('|', 3)
        out.append(f"{'build':<13}{'OK' if brc == '0' else 'FAIL':<6}{tests:<22}{mmss(bs)}")
    except (OSError, ValueError):
        pass
    out.append(f"{'job':<13}{'':<6}{'steps':<22}{'wall':<9}{'what'}")
    for r in rows:
        what = ''
        try:
            what = open(os.path.join(jobs_dir, r['name'], 'what')).read().strip()
        except OSError:
            pass
        status = 'PASS' if r['passed'] else ('FAIL' if r['done'] else 'NOT RUN')
        steps = f"{r['ok']}/{r['ok'] + r['fail']}" + (f" ({r['retried']} retried)" if r['retried'] else '')
        if r['done'] and r['rc'] not in (0, None) and not r['fail']:
            steps += f" exit {r['rc']}"
        out.append(f"{r['name']:<13}{status:<6}{steps:<22}{mmss(r['wall']):<9}{what}")
        for f in r['fails'][:12]:
            out.append(f"{'':<19}- {f}")
        if len(r['fails']) > 12:
            out.append(f"{'':<19}- ... {len(r['fails']) - 12} more (jobs/{r['name']}/test.log)")
    failed = [r['name'] for r in rows if not r['passed']]
    total_ok = sum(r['ok'] for r in rows)
    total = sum(r['ok'] + r['fail'] for r in rows)
    out.append('')
    out.append(f"{'ALL PASSED' if not failed else 'FAILED: ' + ', '.join(failed)} ({total_ok}/{total} steps, {len(rows)} jobs)")
    print('\n'.join(out))
    return 1 if failed or not rows else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
