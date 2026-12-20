"""Export the two synthetic workloads. Does not include application logs or data from user schemas."""
import csv
import json
import math
import re
from pathlib import Path
from bench import DIR, SIZES

OUT = Path('docs/performance')
OUT.mkdir(parents=True,exist_ok=True)


def read(name):
    return json.loads((DIR/(name+'.json')).read_text(encoding='utf8'))


def write(name,rows):
    with (OUT/name).open('w',encoding='utf-8-sig',newline='') as f:
        out = csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator='\n')
        out.writeheader()
        out.writerows(rows)


def export():
    metrics, samples, probes, plans = [], [], [], []
    for label in ('before','after'):
        for n in SIZES:
            result=read(f'{label}-{n}')
            for item in result['load']:
                m=item['summary']
                metrics.append(dict(mode='fixed',**m))
                for num,ms,count,valid,err in item['samples']:
                    samples.append(dict(mode='fixed',phase=label,apps=n,kind=m['kind'],pageSize=m['pageSize'],
                                        clients=m['clients'],page=num,ms=ms,rows=count,valid=valid,error=err))
            for p in result['probes']:
                q=p['queries']
                probes.append(dict(phase=label,apps=n,kind=p['kind'],pageSize=p['size'],
                                   returned=len(p['ids']),total=p['total'],selects=sum(i['calls'] for i in q),
                                   rowsExamined=sum(i['examined'] for i in q)))
                if p['size']==20:
                    plans.append(dict(phase=label,apps=n,kind=p['kind'],pageSize=20,queries=q))
        mixed=read(label+'-mixed')
        for m in mixed['summary']:
            metrics.append(dict(mode='mixed',**m))
        for kind,num,ms,count,valid,err in mixed['samples']:
            samples.append(dict(mode='mixed',phase=label,apps=100000,kind=kind,pageSize=50,clients=16,
                                page=num,ms=ms,rows=count,valid=valid,error=err))
    # Check every summary against the exported samples, without counting the aggregate twice.
    for m in metrics:
        rows=[s for s in samples if all(m[k]==s[k] for k in ('mode','phase','apps','pageSize','clients'))
              and (m['kind']=='Mixed' or m['kind']==s['kind'])]
        assert len(rows)==m['requests'] and sum(s['valid'] for s in rows)==m['correct']
        assert sum(bool(s['error']) for s in rows)==m['errors']
        ordered=sorted(s['ms'] for s in rows)
        assert round(ordered[math.ceil(.95*len(rows))-1],2)==m['p95']
    write('summary.csv',metrics)
    write('samples.csv',samples)
    write('sql-counts.csv',probes)
    plan_text=re.sub(r'bench_[0-9a-f]{10}_', 'bench_',json.dumps(plans,ensure_ascii=False,indent=2))
    (OUT/'explain.json').write_text(plan_text+'\n',encoding='utf8')
    print(len(samples),'requests verified;',len(metrics),'summaries;',len(probes),'probes')


if __name__=='__main__':
    export()
