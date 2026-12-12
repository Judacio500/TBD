"""Second linked game: no demo controls, 3D, private state and reliable events."""
import json
import queue
import subprocess
import sys
import threading
import time
from pathlib import Path

exe = Path(sys.argv[1]).resolve()
p = subprocess.Popen([str(exe)], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                     text=True, encoding='utf-8', bufsize=1)
messages = queue.Queue()
def reader():
    try:
        for line in p.stdout:
            messages.put(json.loads(line))
    finally:
        messages.put(None)
threading.Thread(target=reader, daemon=True).start()
def send(kind, payload, req=None):
    m = dict(version=1, type=kind, payload=payload)
    if req is not None:
        m['id'] = req
    p.stdin.write(json.dumps(m, separators=(',', ':')) + '\n')
    p.stdin.flush()
def receive(kind, predicate=lambda m: True):
    deadline = time.monotonic() + 4
    while True:
        m = messages.get(timeout=max(.01, deadline - time.monotonic()))
        assert m is not None and m['type'] != 'error', m
        if m['type'] == kind and predicate(m):
            return m
        assert time.monotonic() < deadline, kind
def fnv(text):
    h = 2166136261
    for b in text.encode('ascii'):
        h = ((h ^ b) * 16777619) & 0xffffffff
    return h
def entry(node, name):
    return next((e for e in node['value'] if e['key'] == fnv(name)), None)
def entity(s):
    player = entry(s['world'], 'player')
    assert player and entry(player, 'secret') is None
    return player
try:
    init = json.loads(Path('examples/init.ndjson').read_text())['payload']
    init['scene'] = {'player': {'x': 0.0, 'y': 0.0, 'z': 0.0, 'vx': 0.0,
                               'vy': 0.0, 'vz': 0.0, 'action': 'move_3d', 'secret': 42.0}}
    pid = '00000000-0000-4000-8000-000000000011'
    send('init', init, 'r1')
    ready = receive('ready')['payload']['snapshot']
    assert ready['tick'] == 0 and entry(entity(ready), 'z')['value'] == 0
    send('player_join', {'player_id': pid}, 'r2')
    joined = receive('player_joined')['payload']['snapshot']
    entity(joined)
    send('input', {'player_id': pid, 'input_seq': 0, 'mode': 'event',
                   'controls': {'action': 'move_z'}})
    e = receive('game_event')
    assert 'id' not in e and e['payload']['public'] is True and e['payload']['data'] == {'proof': 1}
    assert e['payload']['name'] == 'moved_z' and e['payload']['tick'] > joined['tick']
    over = receive('game_over')
    assert 'id' not in over and over['payload']['tick'] == e['payload']['tick']
    assert over['payload']['results'] == [{'player_id': pid, 'score': 7}]
    snap = receive('snapshot', lambda m: m['payload']['tick'] >= e['payload']['tick'] + 3)['payload']
    assert entry(entity(snap), 'z')['value'] > 0
    send('shutdown', {}, 'r3')
    receive('bye')
    assert p.wait(timeout=3) == 0
    print('Game boundary checks passed (3D, event input, game_event, game_over, public projection).')
finally:
    if p.poll() is None:
        p.kill()
        p.wait()
    p.stdin.close()
    p.stdout.close()
