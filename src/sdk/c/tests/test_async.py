"""Process-level integration test; Python standard library only."""
import json
import queue
import subprocess
import sys
import threading
import time
from pathlib import Path

exe = sys.argv[1] if len(sys.argv) > 1 else str(Path('build') / ('yah-sdk.exe' if sys.platform == 'win32' else 'yah-sdk'))
process = subprocess.Popen([str(Path(exe).resolve())], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding='utf-8', bufsize=1)
messages = queue.Queue()

def read():
    try:
        for line in process.stdout:
            messages.put(json.loads(line))
    except Exception as exc:
        messages.put(exc)
    finally:
        messages.put(None)

threading.Thread(target=read, daemon=True).start()

def send(kind, payload, request=None):
    message = {'version': 1, 'type': kind, 'payload': payload}
    if request is not None:
        message['id'] = request
    process.stdin.write(json.dumps(message, separators=(',', ':')) + '\n')
    process.stdin.flush()

def wait_for(kind, predicate=lambda m: True, timeout=4):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        m = messages.get(timeout=max(.01, end - time.monotonic()))
        assert m is not None and not isinstance(m, Exception), m
        if m['type'] == 'error' and kind != 'error':
            raise AssertionError(m)
        if m['type'] == kind and predicate(m):
            return m['payload']
    raise AssertionError(f'Missing {kind}')

def fnv(text):
    h = 2166136261
    for byte in text.encode('ascii'):
        h = ((h ^ byte) * 16777619) & 0xffffffff
    return h

def player_key(player):
    return fnv('player_' + player.replace('-', '_'))

def entry(node, key):
    return next((e for e in node['value'] if e['key'] == key), None)

def position(snapshot, player, name='x'):
    return entry(entry(snapshot['world'], player_key(player)), fnv(name))['value']

p1 = '00000000-0000-4000-8000-000000000011'
p2 = '00000000-0000-4000-8000-000000000012'
try:
    init = json.loads(Path('examples/init.ndjson').read_text())['payload']
    send('init', init, 'r1')
    ready = wait_for('ready')['snapshot']
    assert ready['tick'] == ready['seq'] == 0
    auto = wait_for('snapshot', lambda m: m['payload']['tick'] >= 6)
    assert auto['seq'] > 0
    assert entry(entry(auto['world'], fnv('player')), fnv('x'))['value'] > 0
    send('player_join', {'player_id': p1}, 'r2')
    first = wait_for('player_joined')['snapshot']
    assert first['seq'] > auto['seq'] and entry(first['world'], player_key(p1))
    assert entry(first['world'], fnv('player')) is None
    send('player_join', {'player_id': p2}, 'r3')
    second = wait_for('player_joined')['snapshot']
    assert second['seq'] > first['seq'] and entry(second['world'], player_key(p2))
    x1, x2 = position(second, p1), position(second, p2)
    send('input', {'player_id': p1, 'input_seq': 0, 'mode': 'state', 'controls': {'move_x': 1, 'move_y': 0}})
    send('input', {'player_id': p2, 'input_seq': 0, 'mode': 'state', 'controls': {'move_x': -1, 'move_y': 0}})
    # Duplicate input must not overwrite the previously accepted state.
    send('input', {'player_id': p1, 'input_seq': 0, 'mode': 'state', 'controls': {'move_x': -1, 'move_y': 0}})
    moved = wait_for('snapshot', lambda m: m['payload']['tick'] >= second['tick'] + 10)
    assert position(moved, p1) > x1 + .1 and position(moved, p2) < x2 - .1
    neutral = wait_for('snapshot', lambda m: m['payload']['tick'] >= moved['tick'] + 40)
    assert position(neutral, p1, 'vx') == position(neutral, p2, 'vx') == 0
    send('player_leave', {'player_id': p1}, 'r4')
    assert wait_for('player_left')['player_id'] == p1
    left = wait_for('snapshot', lambda m: entry(m['payload']['world'], player_key(p1)) is None)
    assert entry(left['world'], player_key(p2))
    send('shutdown', {}, 'r5')
    wait_for('bye')
    assert process.wait(timeout=3) == 0  # Keep stdin open until child exits.
    print('Async checks passed (autonomous ticks, two players, input, timeout, leave, shutdown).')
finally:
    if process.poll() is None:
        process.kill()
        process.wait()
    process.stdin.close()
    process.stdout.close()
