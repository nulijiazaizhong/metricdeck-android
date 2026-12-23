import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = 'com.example.grafana_native'
OUT = Path(__file__).resolve().parents[1] / 'app/build/dashboard-smoke'
ADB = os.environ.get('ADB', 'adb')


def adb(*args):
    return subprocess.check_output([ADB, *map(str, args)], timeout=35)


def screen():
    xml = adb('exec-out', 'uiautomator', 'dump', '/dev/tty').split(b'</hierarchy>')[0]
    root = ET.fromstring(xml + b'</hierarchy>')
    return [(label, list(map(int, re.findall(r'\d+', n.get('bounds')))))
            for n in root.iter('node') if n.get('package') == PACKAGE
            for label in (n.get('text'), n.get('content-desc')) if label]


def tap(pattern):
    for _ in range(5):
        for text, (x, y, right, bottom) in screen():
            if re.fullmatch(pattern, text):
                adb('shell', 'input', 'tap', (x + right) // 2, (y + bottom) // 2)
                return
    raise RuntimeError(f'找不到控件 {pattern}')


def check(stage):
    adb('shell', 'am', 'start', '-S', '-W', '-n', PACKAGE + '/.MainActivity')
    tap('.* · 默认')
    tap('测试看板')
    tap('打开阶段 5 变量看板' if stage == '5' else '打开阶段 4 测试看板')
    time.sleep(3)
    width, height = map(int, re.findall(rb'(\d+)x(\d+)', adb('shell', 'wm', 'size'))[-1])
    expected = [None] * 12
    if stage == '5':
        path = Path(__file__).resolve().parents[1] / 'app/src/test/resources/stage5-cases.json'
        cases = json.loads(path.read_text(encoding='utf-8-sig'))['cases']
        expected = [str(v) for v in next(c for c in cases if c['id'] == 'A01')['expected']]
    seen = set()
    last = []
    for page in range(25):
        texts = [text for text, _ in screen()]
        if page == 0 and not any(('05A 变量验收' if stage == '5' else '04 面板验收') in t for t in texts):
            raise RuntimeError('固定看板未打开')
        if not texts or texts == last:
            break
        last = texts
        png = adb('exec-out', 'screencap', '-p')
        if not png.startswith(b'\x89PNG'):
            raise RuntimeError('截图失败')
        (OUT / f'stage{stage}-{page:02}.png').write_bytes(png)
        starts = [i for i, text in enumerate(texts) if re.match(r'^\d\d · ', text)]
        for i, end in zip(starts, starts[1:] + [len(texts)]):
            number = int(texts[i][:2])
            block = texts[i + 1:end]
            status = '空数据' if stage == '4' and number == 10 else '成功'
            if not any(t.startswith('面板详情 · ') and t.endswith(' · ' + status) for t in block):
                continue
            value = expected[number - 1]
            if value is not None and value not in block:
                if number != 6 or not all(f'{label} {value}' in block for label in ('最小', '最大')):
                    continue
            if number not in seen:
                print(stage, number, status, value or '', flush=True)
                seen.add(number)
        if len(seen) == len(expected):
            return
        adb('shell', 'input', 'swipe', width // 2, int(height * .77), width // 2, int(height * .25), 620)
    raise RuntimeError(f'阶段 {stage} 未通过面板 {sorted(set(range(1, len(expected)+1)) - seen)}')


def check_refresh():
    adb('shell', 'am', 'start', '-S', '-W', '-n', PACKAGE + '/.MainActivity')
    tap('.* · 默认')
    tap('测试看板')
    tap('打开阶段 5 变量看板')
    tap('自动 · 关')
    tap('5s')
    pid = adb('shell', 'pidof', PACKAGE).decode().strip()

    def batches():
        log = adb('logcat', '-d', '--pid=' + pid, '-s', 'DashboardTiming:D').decode()
        return re.findall(r'batch=\d+ calls=\d+ cancelled=\w+ elapsedMs=\d+', log)

    def expect(count, label):
        before = batches()
        time.sleep(6.5)
        after = batches()
        print(label, after[len(before):], flush=True)
        if len(after) != len(before) + count:
            raise RuntimeError(f'{label} 刷新次数异常')

    try:
        expect(1, '前台')
        adb('shell', 'input', 'keyevent', 'HOME')
        time.sleep(1)
        expect(0, '后台')
    finally:
        adb('shell', 'am', 'start', '-W', '-n', PACKAGE + '/.MainActivity')
    expect(1, '恢复前台')
    tap('自动 · 5s')
    tap('关闭')
    tap_status = [text for text, _ in screen()]
    if '自动 · 关' not in tap_status or '101' not in tap_status:
        raise RuntimeError('关闭后看板状态异常')
    expect(0, '已关闭')
    tap('变量 · 5')
    tap('区域')
    before = batches()
    tap('西区')
    time.sleep(1)
    texts = [text for text, _ in screen()]
    if '西区' not in texts or len(batches()) != len(before) + 1:
        raise RuntimeError(f'切换区域未达预期 {batches()[len(before):]}')
    tap('查看看板')
    if '03 · 区域 · 西区' not in [text for text, _ in screen()]:
        raise RuntimeError('变量抽屉关闭后区域未更新')
    print('切换区域', batches()[len(before):], flush=True)
    print(batches(), flush=True)


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    for stage in sys.argv[1:] or ['5', '4']:
        if stage == 'refresh':
            check_refresh()
            continue
        if stage not in ('4', '5'):
            raise ValueError(stage)
        check(stage)
