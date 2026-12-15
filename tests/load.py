"""Use only against a fresh local collector configured for the fake provider."""
from concurrent.futures import ThreadPoolExecutor
from urllib.request import urlopen, Request
from urllib.error import HTTPError
from uuid import uuid4

def turn(token, finish=False):
    data = b'{"text":""}' if finish else b'{"text":"4","first":true}'
    req = Request('http://127.0.0.1:8080/api/turn',data,{'X-Session':token,'Content-Type':'application/json'})
    with urlopen(req, timeout=160) as res:
        events = res.read()
        assert (b'event:saved' in events or b'event:queued' in events) if finish else b'event:ready' in events, events[:120]

tokens = [str(uuid4()) for _ in range(30)]
with ThreadPoolExecutor(30) as pool:
    list(pool.map(turn,tokens))
    print("30 sessions ready")
    try:
        turn(str(uuid4()))
        raise AssertionError('Limit bypassed')
    except HTTPError as ex:
        assert ex.code == 429
        print("31st rejected with 429")
    list(pool.map(lambda token:turn(token,True),tokens))
    print("30 sessions finished")
    token = str(uuid4())
    turn(token)
    turn(token,True)
    print("Slot reused")
