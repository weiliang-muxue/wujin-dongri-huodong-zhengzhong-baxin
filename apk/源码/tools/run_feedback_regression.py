"""Replay private overflow fixtures using actual Android Bitmap/OpenCV on a test emulator.
Build :app:assembleDebug :app:assembleDebugAndroidTest -PemulatorTest first.
Does not install apps, enable accessibility, or send game gestures.
"""
import argparse,subprocess,zipfile,threading
from pathlib import Path

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--adb',required=True);p.add_argument('--serial',required=True)
p.add_argument('--fixtures',type=Path);p.add_argument('--output',type=Path,required=True)
p.add_argument('--hunt-fixtures',type=Path);p.add_argument('--hunt-only',action='store_true')
p.add_argument('--reported-fixtures',type=Path)
p.add_argument('--dispatch-fixtures',type=Path)
p.add_argument('--huawei-fixtures',type=Path)
p.add_argument('--huawei-start-index',type=int,choices=range(20),default=0,help='First Huawei image case in a replay shard')
p.add_argument('--huawei-end-index',type=int,choices=range(1,21),default=20,help='Exclusive final Huawei image case in a replay shard')
p.add_argument('--adaptive-layouts',action='store_true')
p.add_argument('--bullseye-fixtures',type=Path)
p.add_argument('--bullseye-zoom-only',action='store_true',help='Run content-scale, partial-board and negative layout checks after a recorded normal-layout run')
p.add_argument('--bullseye-button-only',action='store_true',help='Run upper-page and independently moved start-button layout checks')
p.add_argument('--manual-navigation-fixtures',type=Path,help='Private video-315.png rally list for manual calibration navigation checks')
p.add_argument('--return-fixtures',type=Path,help='Private Xiaomi rally / returning / returned screenshots')
p.add_argument('--timer-fixtures',type=Path,help='39 exported march timer strips and timers.tsv from MarchTrackingScaleCheck')
p.add_argument('--counter-fixtures',type=Path,help='Private actual counter crops and counts.tsv; no supplied OCR answers')
p.add_argument('--loop-fixtures',type=Path,help='Full map pipeline recording fixtures exported by HuntLoopReplayCheck')
p.add_argument('--search-fixtures',type=Path,help='Private search row variants and independent .properties annotations')
p.add_argument('--switch-recording',type=Path,help='Private latest rally screenshot with manually inspected 41/55 second timers')
p.add_argument('--queue-clocks',type=Path,help='Private bear screenshot with three visible march clocks (6/32/76 seconds)')
p.add_argument('--paging-fixtures',type=Path,help='Private short-countdown recording frames')
p.add_argument('--restart-fixtures',type=Path,help='Private end/reopen recording frames')
p.add_argument('--restart-start-index',type=int,choices=range(5),default=0,help='Resume at a size group after a recorded partial run')
p.add_argument('--opencv-threads',type=int,choices=range(9),default=0,help='OpenCV test process thread count; 0 uses its default')
p.add_argument('--queue-drawer',type=Path,help='Private expanded field queue with six idle rows')
p.add_argument('--suite',action='append',choices=['core','session','switch','presets','scale','restart','bullseye','manual-navigation','march-presence','queue-drawer','queue-clocks','adaptive','huawei','huawei-bear','direct','reported','marches','return','march-timers','counter','loop','search','paging','overlay','hunt','feedback','countdown','compat'],help='Run selected suites; default runs every supplied suite')
p.add_argument('--adaptive-bear-only',action='store_true')
p.add_argument('--adaptive-start-index',type=int,choices=range(11),default=0,help='First hunt page, or first of three bear pages with --adaptive-bear-only')
p.add_argument('--adaptive-end-index',type=int,choices=range(1,12),default=11,help='Exclusive final adaptive page; bear-only default includes all three pages')
p.add_argument('--adaptive-hunt-only',action='store_true',help='Skip bear-layout cases when assigning hunt pages to separate test devices')
a=p.parse_args()
if a.huawei_start_index>=a.huawei_end_index:p.error('Huawei start index must precede end index')
if a.adaptive_start_index>=a.adaptive_end_index:p.error('Adaptive start index must precede end index')
if a.adaptive_bear_only and a.adaptive_hunt_only:p.error('Select either bear or hunt layout checks')
if a.adaptive_bear_only and a.adaptive_start_index>=min(a.adaptive_end_index,3):p.error('Bear start index must precede the final bear page (at most 3)')
if not a.serial.startswith('emulator-'):p.error('Use a dedicated emulator')
if (not a.suite or any(suite in a.suite for suite in ('feedback','countdown','compat'))) and not a.fixtures:
    p.error('Base image fixtures are required for feedback, countdown and compatibility suites')
if (a.reported_fixtures or a.dispatch_fixtures) and not a.hunt_fixtures:p.error('Hunt fixtures are required for reported/dispatch checks')
if a.suite and 'march-timers' in a.suite and not a.timer_fixtures:p.error('March timer checks require --timer-fixtures')
if a.suite and 'manual-navigation' in a.suite and not a.manual_navigation_fixtures:p.error('Manual navigation checks require --manual-navigation-fixtures')
if a.suite and 'queue-drawer' in a.suite and not a.queue_drawer:p.error('Queue drawer checks require --queue-drawer')
if a.suite and 'march-presence' in a.suite and not a.return_fixtures:p.error('March presence checks require --return-fixtures')
if a.suite and 'loop' in a.suite and not a.loop_fixtures:p.error('Full map checks require --loop-fixtures')
if a.suite and 'search' in a.suite and not a.search_fixtures:p.error('Search checks require --search-fixtures')
if a.suite and 'switch' in a.suite and not a.switch_recording:p.error('Switch checks require --switch-recording')
if a.suite and 'queue-clocks' in a.suite and not a.queue_clocks:p.error('Queue clock checks require --queue-clocks')
if a.bullseye_zoom_only and a.bullseye_button_only:p.error('Select either bullseye zoom or button checks')
if a.adaptive_layouts and not (a.hunt_fixtures and a.huawei_fixtures):p.error('Adaptive layouts require hunt and Huawei fixtures')
root=Path(__file__).resolve().parents[1];a.output.mkdir(parents=True,exist_ok=True)
def wanted(name):return not a.suite or name in a.suite
main=root/'app/build/outputs/apk/debug/app-debug.apk'
tests=root/'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'
bundle=a.output/'android-feedback-input';bundle.mkdir(exist_ok=True)
for folder in ('lib','assets/feedback','assets/reference','assets/hunt','fixtures'):(bundle/folder).mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(main) as z:
    for lib in ('libc++_shared.so','libopencv_java4.so'):
        (bundle/'lib'/lib).write_bytes(z.read('lib/x86_64/'+lib))
    for name in z.namelist():
        if name.startswith(('assets/feedback/','assets/reference/','assets/hunt/')) and name.endswith(('.png','.json')):
            (bundle/name).write_bytes(z.read(name))
if a.fixtures:
    for name in ['reported-overflow.png','huawei-map.png','xiaomi-list.png','countdown-list.png','too-late.png']+[f'video-{s}.png' for s in (170,250,270,315,358,411,691,718,751,771,780,816,820)]:
        (bundle/'fixtures'/name).write_bytes((a.fixtures/name).read_bytes())
(bundle/'app.apk').write_bytes(main.read_bytes());(bundle/'tests.apk').write_bytes(tests.read_bytes())
if a.queue_drawer:(bundle/'fixtures/queue-drawer.jpg').write_bytes(a.queue_drawer.read_bytes())
if a.switch_recording:(bundle/'fixtures/switch-list.jpg').write_bytes(a.switch_recording.read_bytes())
if a.queue_clocks:(bundle/'fixtures/queue-clocks.jpg').write_bytes(a.queue_clocks.read_bytes())
if a.counter_fixtures:
    target=bundle/'counter-fixtures';target.mkdir(exist_ok=True)
    for source in a.counter_fixtures.iterdir():
        if source.is_file() and (source.suffix=='.png' or source.name=='counts.tsv'):(target/source.name).write_bytes(source.read_bytes())
if a.hunt_fixtures:
    for name in ['map','giant_search','giant_detail','rally','giant_formation','map_one','beast_search','beast_detail','beast_formation','low_energy','energy']:
        (bundle/'fixtures'/f'{name}.png').write_bytes((a.hunt_fixtures/f'{name}.png').read_bytes())
if a.reported_fixtures:
    for name in ('reported-map','reported-level'):
        (bundle/'fixtures'/f'{name}.png').write_bytes((a.reported_fixtures/f'{name}.png').read_bytes())
if a.dispatch_fixtures:
    (bundle/'fixtures/reported-deploy.png').write_bytes((a.dispatch_fixtures/'reported-deploy.png').read_bytes())
if a.huawei_fixtures:
    for name in ('huawei-giant','huawei-formation','huawei-giant-video','huawei-map-video','huawei-bear-list'):
        (bundle/'fixtures'/f'{name}.png').write_bytes((a.huawei_fixtures/f'{name}.png').read_bytes())
if a.bullseye_fixtures:
    for name in ('bullseye-home','bullseye-board'):
        (bundle/'fixtures'/f'{name}.png').write_bytes((a.bullseye_fixtures/f'{name}.png').read_bytes())
if a.manual_navigation_fixtures:
    (bundle/'fixtures/video-315.png').write_bytes((a.manual_navigation_fixtures/'video-315.png').read_bytes())
if a.return_fixtures:
    for name in ('xiaomi-rally','xiaomi-returning','xiaomi-returned-toast','xiaomi-returned'):
        (bundle/'fixtures'/f'{name}.jpg').write_bytes((a.return_fixtures/f'{name}.jpg').read_bytes())
if a.timer_fixtures:
    target=bundle/'timer-fixtures';target.mkdir(exist_ok=True)
    for source in a.timer_fixtures.iterdir():
        if source.is_file() and (source.suffix=='.png' or source.name=='timers.tsv'):
            (target/source.name).write_bytes(source.read_bytes())
if a.loop_fixtures:
    target=bundle/'loop-fixtures';target.mkdir(exist_ok=True)
    for name in ('map-2','map-8','zoom-0.98','zoom-1.02','covered-row','dimmed'):
        (target/(name+'.png')).write_bytes((a.loop_fixtures/(name+'.png')).read_bytes())
if a.paging_fixtures:
    for second in (6,12,18):
        name=f'paging-{second}.png'
        (bundle/'fixtures'/name).write_bytes((a.paging_fixtures/name).read_bytes())
if a.search_fixtures:
    target=bundle/'search-fixtures';target.mkdir(exist_ok=True)
    for name in ('event-present-1.0','event-present-0.98','event-removed-1.0','giant-first-1.02','event-selected','giant-selected','plus-enabled-1.0','minus-disabled-1.02'):
        for extension in ('.png','.properties'):(target/(name+extension)).write_bytes((a.search_fixtures/(name+extension)).read_bytes())
if a.restart_fixtures:
    if not a.hunt_fixtures:p.error('Restart checks also need the original hunt fixtures')
    for name in ('restart-map','restart-search','restart-paused-search'):
        (bundle/'fixtures'/f'{name}.png').write_bytes((a.restart_fixtures/f'{name}.png').read_bytes())
def adb(*args,timeout=180):
    r=subprocess.run([a.adb,'-s',a.serial,*args],capture_output=True,text=True,encoding='utf-8',errors='replace',timeout=timeout)
    if r.returncode:raise RuntimeError(r.stdout+r.stderr)
    return r.stdout
remote='/data/local/tmp/wujin-queue-2120' if a.queue_drawer else '/data/local/tmp/wujin-feedback-210'
print(adb('shell','mkdir','-p',remote),flush=True)
print(adb('push',str(bundle)+'/.',remote,timeout=300),flush=True)
with (a.output/'android-feedback-runtime.txt').open('w',encoding='utf-8') as log:
    log.write(f'OpenCV test threads={a.opencv_threads}; 0 means default\n');log.flush()
    def run(entry,args):
        command=[a.adb,'-s',a.serial,'shell',f'OPENCV_FOR_THREADS_NUM={a.opencv_threads} CLASSPATH={remote}/app.apk:{remote}/tests.apk app_process /system/bin cn.local.winterbear.{entry} '+args]
        process=subprocess.Popen(command,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,encoding='utf-8',errors='replace')
        # All pixel suites are slower under software-only emulation, including
        # the reported-level/glyph checks. Keep a bounded timeout for every suite.
        limit=300 if entry=='OverlayUiRuntimeCheck' else 600 if entry=='RuntimeCoreCheck' else 7200
        timer=threading.Timer(limit,process.kill);timer.start();lines=[]
        try:
            for line in process.stdout:
                lines.append(line);log.write(line);log.flush();print(line,end='',flush=True)
            process.wait()
        finally:timer.cancel()
        if process.returncode:raise RuntimeError('Android runtime exited early; see android-feedback-runtime.txt')
        return ''.join(lines)
    if wanted('core'):
        core=run('RuntimeCoreCheck',remote+'/simulation')
        if '0 failures' not in core:raise RuntimeError('ART test result missing')
    if a.counter_fixtures and wanted('counter'):
        result=run('MarchCounterRuntimeCheck',f'{remote}/counter-fixtures {remote}/assets')
        if 'ANDROID ACTUAL COUNTER PASS:' not in result:raise RuntimeError('Actual pixel counter checks missing')
    if wanted('session'):
        state=run('HuntStateRuntimeCheck','')
        if 'ANDROID HUNT STATE PASS: 4' not in state:raise RuntimeError('Hunt state regression missing')
        controller=run('HuntControllerStateRuntimeCheck','')
        if 'ANDROID HUNT CONTROLLER PASS: 10' not in controller:raise RuntimeError('Hunt controller regression missing')
        restart=run('HuntRestartRuntimeCheck','')
        if 'ANDROID HUNT RESTART CONTROLLER PASS: 24' not in restart:raise RuntimeError('Hunt restart state regression missing')
        bullseye=run('BullseyeSessionRuntimeCheck','')
        if 'ANDROID BULLSEYE SESSION PASS: 14' not in bullseye:raise RuntimeError('Bullseye session regression missing')
    if a.queue_clocks and wanted('queue-clocks'):
        result=run('TaskSwitchRuntimeCheck',f'queue-clocks {remote}/lib {remote}/assets {remote}/fixtures/queue-clocks.jpg')
        if 'ANDROID BEAR QUEUE CLOCKS PASS' not in result:raise RuntimeError('Actual bear queue clocks missing')
    if a.switch_recording and wanted('switch'):
        result=run('TaskSwitchRuntimeCheck',f'{remote}/lib {remote}/assets {remote}/fixtures/switch-list.jpg {remote}/switch-config')
        for marker in ('ANDROID SWITCH CANCELLATION PASS','ANDROID LATEST RECORDING PASS','ANDROID SWITCH PIXELS PASS'):
            if marker not in result:raise RuntimeError('Task switch regression incomplete: '+marker)
    if wanted('presets'):
        result=run('PresetSettingsRuntimeCheck',f'{remote}/assets {remote}/preset-config')
        if 'ANDROID PRESET SETTINGS PASS: 68' not in result:raise RuntimeError('Preset settings regression result missing')
    if wanted('scale'):
        result=run('AdaptiveScaleRuntimeCheck',f'{remote}/lib {remote}/assets')
        if 'ANDROID ADAPTIVE SCALE PASS: 50' not in result:raise RuntimeError('Adaptive scale regression missing')
    if a.restart_fixtures and wanted('restart'):
        result=run('HuntRestartRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {a.restart_start_index}')
        if 'ANDROID HUNT RESTART CONTROLLER PASS: 24' not in result:raise RuntimeError('Restart controller regression missing')
        expected=19-a.restart_start_index*3
        if f'ANDROID HUNT RESTART IMAGE PASS: {expected} ' not in result:raise RuntimeError('Restart image regression missing')
    if a.bullseye_fixtures and wanted('bullseye'):
        variant=' button' if a.bullseye_button_only else ' zoom' if a.bullseye_zoom_only else ''
        result=run('BullseyeLayoutRuntimeCheck',f'{remote}/lib {remote}/fixtures'+variant)
        expected='ANDROID BULLSEYE UPPER BUTTON PASS: 10 ' if a.bullseye_button_only else 'ANDROID BULLSEYE LAYOUT PASS: 8 ' if a.bullseye_zoom_only else 'ANDROID BULLSEYE LAYOUT PASS: 28 '
        if expected not in result:raise RuntimeError('Bullseye layout result missing/incomplete')
    if a.manual_navigation_fixtures and wanted('manual-navigation'):
        result=run('ManualNavigationRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/manual-navigation')
        if 'ANDROID MANUAL NAVIGATION PASS: 15 ' not in result:raise RuntimeError('Manual navigation result missing/incomplete')
    if a.queue_drawer and wanted('queue-drawer'):
        result=run('QueueDrawerRuntimeCheck',f'{remote}/lib {remote}/assets {remote}/fixtures/queue-drawer.jpg')
        if 'ANDROID QUEUE DRAWER PASS' not in result:raise RuntimeError('Queue drawer checks incomplete')
    if a.return_fixtures and wanted('march-presence'):
        result=run('MarchPresenceRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets')
        if 'ANDROID MARCH PRESENCE PASS: 6 ' not in result:raise RuntimeError('March presence result missing/incomplete')
    if a.loop_fixtures and wanted('loop'):
        result=run('HuntLoopRuntimeCheck',f'{remote}/lib {remote}/loop-fixtures {remote}/assets')
        if 'ANDROID FULL LOOP PASS: 6 ' not in result:raise RuntimeError('Full map loop result missing/incomplete')
    if a.search_fixtures and wanted('search'):
        result=run('SearchLayoutRuntimeCheck',f'{remote}/lib {remote}/search-fixtures {remote}/assets')
        if 'ANDROID SEARCH LAYOUT PASS: 8;' not in result:raise RuntimeError('Search layout result missing/incomplete')
    if a.adaptive_layouts and wanted('adaptive'):
        part='bear' if a.adaptive_bear_only else 'hunt' if a.adaptive_hunt_only else 'all'
        result=run('AdaptiveRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/adaptive-calibration {part} {a.adaptive_start_index} {a.adaptive_end_index}')
        if 'ANDROID ADAPTIVE PASS:' not in result:raise RuntimeError('Adaptive image result missing')
        if a.adaptive_bear_only and f'ANDROID ADAPTIVE PASS: {2*(min(a.adaptive_end_index,3)-a.adaptive_start_index)} ' not in result:raise RuntimeError('Bear adaptive shard incomplete')
    if a.huawei_fixtures and wanted('huawei'):
        result=run('HuaweiRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/huawei-calibration {a.huawei_start_index} {a.huawei_end_index}')
        expected=f'ANDROID HUAWEI RANGE PASS: {a.huawei_start_index}..{a.huawei_end_index} checks={a.huawei_end_index-a.huawei_start_index}'
        if expected not in result:raise RuntimeError('Huawei image range result missing')
    if a.huawei_fixtures and a.suite and 'huawei-bear' in a.suite:
        result=run('HuaweiRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/huawei-calibration bear')
        if 'ANDROID HUAWEI BEAR PASS: 1' not in result:raise RuntimeError('Huawei bear regression missing')
    if a.dispatch_fixtures and wanted('direct'):
        result=run('DirectDeployRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/direct-deploy')
        if 'ANDROID DIRECT DEPLOY PASS: 18 image checks;' not in result:raise RuntimeError('Direct deployment result missing')
    if a.reported_fixtures and wanted('reported'):
        result=run('HuntReportedRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets')
        if 'ANDROID REPORTED PASS:' not in result:raise RuntimeError('Reported regression result missing')
    if a.reported_fixtures and a.suite and 'marches' in a.suite:
        result=run('HuntReportedRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets maps')
        if 'ANDROID REPORTED PASS: 12' not in result:raise RuntimeError('March image regression result missing')
    if a.return_fixtures and wanted('return'):
        result=run('HuntReturnRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets')
        if 'ANDROID RETURN PASS: 32' not in result:raise RuntimeError('Return image regression result missing')
    if a.timer_fixtures and wanted('march-timers'):
        result=run('MarchTimerScaleRuntimeCheck',f'{remote}/lib {remote}/assets {remote}/timer-fixtures {remote}/march-timers.tsv')
        if 'ANDROID MARCH TIMER SCALE PASS: 195 checks;' not in result:raise RuntimeError('March timer scale regression missing')
        (a.output/'march-timers.tsv').write_text(adb('shell','cat',f'{remote}/march-timers.tsv'),encoding='utf-8')
    if a.paging_fixtures and wanted('paging'):
        result=run('BearPagingRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/paging-calibration')
        if 'ANDROID PAGING PASS: 15' not in result:raise RuntimeError('Paging regression result missing')
    if a.suite and 'overlay' in a.suite:
        result=run('OverlayUiRuntimeCheck',f'{remote}/overlay-ui')
        if 'ANDROID OVERLAY UI PASS: 48' not in result:raise RuntimeError('Overlay UI regression result missing')
        if 'ANDROID PRESET PICKER PASS: 12' not in result:raise RuntimeError('Preset picker regression result missing')
        if 'ANDROID COLLAPSED STATUS PASS: 384' not in result:raise RuntimeError('Collapsed status regression result missing')
        overlay_output=a.output/'overlay-ui'
        overlay_output.mkdir(parents=True,exist_ok=True)
        render_names=['preset-picker.png']
        for label in ('打熊','靶心','巨兽','野兽'):
            for state in ('expanded','collapsed'):
                render_names.append(f'{label}-{state}.png')
        for name in render_names:
            transfer=subprocess.run([a.adb,'-s',a.serial,'exec-out','cat',f'{remote}/overlay-ui/{name}'],
                                    capture_output=True,timeout=30,check=True)
            (overlay_output/name).write_bytes(transfer.stdout)
        print(f'Overlay renders saved to {overlay_output}',flush=True)
    if a.hunt_fixtures and wanted('hunt'):
        result=run('HuntRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets')
        if 'ANDROID HUNT PASS:' not in result:raise RuntimeError('Hunt image test result missing')
    if a.hunt_only:raise SystemExit(0)
    if wanted('feedback'):
        result=run('FeedbackRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets')
        if 'ANDROID OPENCV PASS: 17 image cases;' not in result:raise RuntimeError('Native image test result missing')
    if wanted('countdown'):
        result=run('CountdownRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets')
        if 'ANDROID COUNTDOWN PASS: 21 cases;' not in result:raise RuntimeError('Countdown/cancel image test result missing')
    if wanted('compat'):
        result=run('CompatibilityRuntimeCheck',f'{remote}/lib {remote}/fixtures {remote}/assets {remote}/calibration')
        if 'ANDROID COMPAT PASS: 16 real image cases;' not in result:raise RuntimeError('Compatibility image test result missing')
