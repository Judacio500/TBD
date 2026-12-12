"""C02 pipe smoke: typed world, sequence ordering, reliable/state controls, events and shutdown."""
import json
import subprocess
import sys
import threading
import queue

ROOM = '00000000-0000-4000-8000-000000000001'
GAME = '00000000-0000-4000-8000-000000000002'
PLAYER = '00000000-0000-4000-8000-000000000003'
def snap(seq, x):
    return dict(room_id=ROOM, seq=seq, tick=seq, world=dict(type='dict', value=[dict(key=4245442695,type='float',value=x)]))

def run(binary):
    p = subprocess.Popen([binary], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, encoding='utf-8')
    out, err = queue.Queue(), queue.Queue()
    def read(stream, q):
        for line in stream: q.put(line)
    threading.Thread(target=read,args=(p.stdout,out),daemon=True).start()
    threading.Thread(target=read,args=(p.stderr,err),daemon=True).start()
    def send(typ,payload,req=None):
        m = dict(version=1,type=typ,payload=payload)
        if req: m['id']=req
        p.stdin.write(json.dumps(m,separators=(',',':'))+'\n'); p.stdin.flush()
    try:
        send('init_view',dict(game_id=GAME,game_version='1.0.0',player_id=PLAYER,snapshot=snap(0,0)), 'i1')
        assert json.loads(out.get(timeout=5)) == dict(version=1,type='view_ready',id='i1',payload={})
        frames = [json.loads(out.get(timeout=5)) for _ in range(2)]
        assert {m['payload']['mode'] for m in frames} == {'event','state'}
        assert all(m['type']=='input' and 'id' not in m and m['payload']['controls']['move_x']==1 for m in frames)
        send('snapshot',snap(2,2)); send('snapshot',snap(1,999))
        send('game_event',dict(event_id=GAME,tick=2,name='test',data={},public=True))
        assert err.get(timeout=5).strip()=='VIEW_FIXTURE_OK'
        send('shutdown',{},'s1')
        assert json.loads(out.get(timeout=5))==dict(version=1,type='bye',id='s1',payload={})
        assert p.wait(timeout=3)==0
        print('C02 native smoke passed')
    finally:
        if p.poll() is None: p.kill(); p.wait()

if __name__=='__main__': run(sys.argv[1])
