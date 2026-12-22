from pathlib import Path
import csv,json
from openpyxl import load_workbook
from column_distance import distances,ROOT
def read(path):
    if path.suffix=='.csv':
        with path.open(encoding='utf-8-sig',newline='') as f:return list(csv.reader(f))
    wb=load_workbook(path,read_only=True)
    x=[[str(v) if v is not None else '' for v in r] for r in wb.active.values];wb.close()
    return x
def load(p):return json.loads((ROOT/p).read_text(encoding='utf8'))
def parse(p):
    labels=load('evaluation/'+p.name[0]+'.gold.json')
    source=load('data/source/'+p.name[0]+'.json')
    h,*rows=read(p)
    assert h==[x['header'] for x in labels]==[x['header'] for x in source]
    assert all('gold' not in x for x in source)
    assert all(len(r)==len(h) for r in rows)
    return [{x['gold']:r[i] for i,x in enumerate(labels) if x['gold']!='NONE'} for r in rows]
s={p.stem:parse(p) for p in (ROOT/'data/examples').glob('*')}
assert len(s)==22
assert s['A_normal']==s['C_normal']==s['A_r3']
for k in 'AB':
    assert s[k+'_missing'][0]['sample_no']==''
    assert s[k+'_type'][0]['measured']=='待核'
    assert s[k+'_range'][0]['measured']=='-1'
    assert s[k+'_date'][0]['tested']=='2026-02-30'
    assert s[k+'_unit'][0]['unit']=='kg'
    assert s[k+'_duplicate'][-1]==s[k+'_duplicate'][0]
    assert s[k+'_inconsistent'][1]['issued']<s[k+'_inconsistent'][1]['tested']
x,y,z=[s['A_r'+str(i)] for i in range(1,4)]
assert x[:-1]==y and x[-1]==x[1] and y[0]['unit']=='kg' and z[0]['unit']=='V'
assert s['A_format'][0]['measured']==' ３５．７ ' and s['A_format'][0]['unit']=='伏特' and s['A_format'][1]['unit']=='安培'
keys=[r['id'] for r in load('config/standard.json')]
p={f.name[0]:parse(f) for f in (ROOT/'data/probe').glob('*120*')}
assert set(p)==set('ABD') and all(len(v)==120 for v in p.values())
refs=read(ROOT/'data/reference/AB_standard_240.csv')
assert refs[1:]==[[r[k] for k in keys] for r in p['A']+p['B']]
assert not set(r['report_no'] for r in p['D']) & set(r['report_no'] for r in p['A']+p['B'])
assert len(read(ROOT/'data/reference/AB_voltage.csv'))==121 and len(read(ROOT/'data/probe/D_voltage.csv'))==61
assert all(len(r)==12 for data in s.values() for r in data)
print('数据检查通过。22 个业务样例，3 张 120 行来源表，240 行标准参考表，2 张同量纲探针表。')
