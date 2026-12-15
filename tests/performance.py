"""Synthetic interviews. Requires isolated collector, empty test Jira. No message content is logged."""
from concurrent.futures import ThreadPoolExecutor
from urllib.request import urlopen, Request
from urllib.error import HTTPError
from uuid import uuid4
from time import perf_counter as clock, sleep
from collections import Counter
import json, sys, math

script = [
    "Wyszukiwanie zamkniętych szans sprzedaży jest za wolne, gdy ustawiam kilka filtrów.",
    "Wczoraj po wybraniu etapu sprzedaży i zakresu dat czekałem około minuty.",
    "Powtarza się to trzy razy w tygodniu i wtedy szukam informacji w notatkach ze spotkań.",
    "Najczęściej chodzi o odnalezienie ustaleń z ostatniej rozmowy z klientem.",
    "Kiedy trafiam na długą listę wyników, otwieram kilka zakładek i ręcznie porównuję opisy.",
    "Przydałoby się sortowanie według trafności oraz zapisywanie filtrów.",
    "Podoba mi się za to układ karty klienta i czytelna historia kontaktów.",
    "To już wszystko, dziękuję."
]
def request(pair):
    i,step=pair
    body=json.dumps(dict(text=str(i%5+1) if step==0 else script[step] if step>0 else "", first=step==0)).encode()
    req=Request("http://127.0.0.1:8080/api/turn",body,{"X-Session":tokens[i],"Content-Type":"application/json"})
    start=clock()
    row=dict(session=i,step=step+1,start=round(start-zero,3),status="incomplete")
    try:
        with urlopen(req, timeout=185) as res:
            for line in res:
                if line.startswith(b'event:'):
                    event=line[6:].strip().decode()
                    if event=="delta": row.setdefault("first",round(clock()-start,3))
                    if event=="answer": row["answer"]=round(clock()-start,3)
                    if event in ("ready","saved","queued","failed","interrupted"): row["status"]=event
    except HTTPError as e: row["status"]=str(e.code)
    except Exception as e: row["status"]=type(e).__name__
    row["elapsed"]=round(clock()-start,3)
    return row

def stats(rows,k):
    vals=sorted(r[k] for r in rows if k in r)
    return [len(vals)]+[vals[math.ceil(p*len(vals))-1] for p in (.5,.95,1)] if vals else []
def run(step):
    part=list(pool.map(request,[(i,step) for i in active]))
    results.extend(part)
    print(step+1,dict(Counter(r['status'] for r in part)),stats(part,'elapsed'),file=sys.stderr,flush=True)
    return [r["session"] for r in part if r["status"]=="ready"]

zero=clock()
results=[]
rounds=int(sys.argv[1])
outage = sys.argv[3]=="outage"
if outage:
    urlopen('http://127.0.0.1:18089/test/down').close()
for cycle in range(int(sys.argv[2])):
    tokens=[str(uuid4()) for _ in range(31)]
    active=[cycle*31+i for i in range(30)]
    if cycle: tokens=['']*(cycle*31)+tokens
    with ThreadPoolExecutor(30) as pool:
        for step in range(rounds):
            active=run(step)
            if rounds==8 and step==0 and len(active)==30:
                extra=request((len(tokens)-1,0))
                print('extra',extra['status'],file=sys.stderr)
                results.append(extra)
            if not active: break
            sleep(1)
        if active: run(-1)
elapsed=round(clock()-zero,3)
def attachments():
    with urlopen("http://127.0.0.1:18089/rest/api/2/issue/TEST-1?fields=attachment") as res:
        return json.load(res)["fields"]["attachment"]
initial=len(attachments())
if outage:
    urlopen("http://127.0.0.1:18089/test/up").close()
expected=30*int(sys.argv[2])
files=attachments()
deadline=clock()+65
while len(files)<expected and clock()<deadline and any(r['status']=='queued' for r in results):
    sleep(1)
    files=attachments()
with urlopen("http://127.0.0.1:18089/test/usage") as res:
    usage=json.load(res)
summary=dict(seconds=elapsed,initial=initial,observed=round(clock()-zero,3),attachments=len(files),unique=len(set(f['filename'] for f in files)),
             states=dict(Counter(r['status'] for r in results)),
             first=stats(results,'first'),answer=stats(results,'answer'),
             save=stats([r for r in results if not r['step']],'elapsed'))
print(summary,file=sys.stderr)
print(json.dumps(dict(summary=summary,usage=usage,requests=results)))
assert len(files)==summary["unique"]==expected
assert not any(r['status'] in ('failed','interrupted','incomplete') for r in results)
if outage:
    assert initial==0 and summary['states']['queued']==expected
if rounds==8:
    assert summary['states']['429']==int(sys.argv[2]) and summary['answer'][0]==8*expected
