"""教学预试。仅对同为电压、单位为 V 的两数值列比较经验分布。标准库即可运行。"""
from pathlib import Path
import csv
import math

ROOT=Path(__file__).resolve().parents[1]
def columns(path):
    with path.open(encoding='utf-8-sig',newline='') as f:
        header,*data=csv.reader(f)
    if not data or not all(len(r)==len(header) for r in data):
        raise ValueError('空表或行宽不符')
    return {h:[float(row[i]) for row in data] for i,h in enumerate(header)}

def w1(a,b):
    """等质量样本的一维 W1。对两个经验累积分布函数之差的绝对值积分。"""
    x,y=sorted(a),sorted(b)
    if not x or not y or not all(map(math.isfinite,x+y)):
        raise ValueError('请传入两个非空有限数值列')
    m,n=len(x),len(y)
    i=j=0
    previous=min(x[0],y[0]);total=0.
    for v in sorted(set(x+y)):
        total+=(v-previous)*abs(i/m-j/n)
        while i<m and x[i]==v:i+=1
        while j<n and y[j]==v:j+=1
        previous=v
    return total

def distances():
    refs=columns(ROOT/'data/reference/AB_voltage.csv')
    source=columns(ROOT/'data/probe/D_voltage.csv')
    return {s:{t:w1(v,w) for t,w in refs.items()} for s,v in source.items()}

if __name__=='__main__':
    assert w1([1,2],[1,2])==0
    assert abs(w1([0],[1,2,3])-2)<1e-10
    assert abs(w1([0,3],[0,1,3])-0.5)<1e-10
    for s,row in distances().items():
        print(s, '  '.join(f'{t} {d:.4f} V' for t,d in row.items()), '距离最近', min(row,key=row.get))
