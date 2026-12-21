"""Read-only check of the archived phase 1-6 results. Python standard library only."""
import csv
import math
import re
import statistics
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
REPORTS = ROOT / 'docs' / 'approval'
PERF = ROOT / 'docs' / 'performance'


def require(ok, item):
    if not ok:
        raise ValueError(f'Archive mismatch: {item}')


def read_csv(name):
    with (PERF / name).open(encoding='utf-8-sig', newline='') as stream:
        return list(csv.DictReader(stream))


def performance():
    def key(row):
        return tuple(row[k] for k in ('mode', 'phase', 'apps', 'pageSize', 'clients', 'kind'))

    samples = read_csv('samples.csv')
    groups = defaultdict(list)
    for row in samples:
        k = key(row)
        groups[k].append(row)
        if row['mode'] == 'mixed':
            groups[k[:-1] + ('Mixed',)].append(row)
    summary = read_csv('summary.csv')
    require(len(samples) == 8156 and len(summary) == len(groups) == 30, 'sample or group counts')
    for row in summary:
        k = key(row)
        batch = groups.pop(k)
        times = sorted(float(r['ms']) for r in batch)
        n = len(batch)
        expected = dict(requests=n, correct=sum(int(r['valid']) for r in batch),
                        errors=sum(bool(r['error']) for r in batch),
                        mean=statistics.mean(times), p50=statistics.median(times),
                        p95=times[math.ceil(.95 * n) - 1], p99=times[math.ceil(.99 * n) - 1])
        for field, value in expected.items():
            require(round(value, 2) == float(row[field]), (k, field, value, row[field]))
        # Duration and rate were independently rounded to four and two decimals.
        seconds, rps = float(row['seconds']), float(row['rps'])
        require(n / (seconds + .00005) <= rps + .005 and n / (seconds - .00005) >= rps - .005,
                (k, 'rps'))
        if row['kind'] == 'Mixed':
            print(row['phase'], 'valid', row['correct'], '/', n, 'P50', row['p50'],
                  'P95', row['p95'], 'RPS', rps, 'errors', row['errors'])
    print('PASS 8156 samples, 30 summary rows including both mixed totals')


def reports():
    archive = REPORTS / 'archive.md'
    for target in re.findall(r'\]\(([^)]+)\)', archive.read_text(encoding='utf-8')):
        if not target.startswith(('https://', '#')):
            require((archive.parent / target.split('#')[0]).is_file(), target)
    first = (ROOT / 'boc-core-workflow' / 'README.md').read_text(encoding='utf-8')
    require('实例 2615' in first and '停止服务及数据库' in first, 'phase 1 restart case')
    for phase in range(3, 7):
        name = 'verification.txt' if phase == 3 else f'phase{phase}-verification.txt'
        report = (REPORTS / name).read_text(encoding='utf-8')
        require('Traceback' not in report and 'PASS' in report, name)
        require(report.count('claims=1/2 duplicate replies=4/4 approvals=1') == 10, name)
        if phase == 4:
            require('23 20 3 0 0' in report, name)
        if phase in (5, 6):
            tasks = 80 if phase == 5 else 81
            require(f'pending or uncleared {tasks} {tasks} 0' in report and
                    'PASS local cross-service audit' in report, name)
        if phase == 6:
            require('remaining actionable / failed 139 139 4 0 0' in report and
                    'PASS notification audit' in report, name)
    print('PASS archive links, restart case, concurrency and audit records')


if __name__ == '__main__':
    performance()
    reports()
