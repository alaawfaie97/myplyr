"""Smoke-test the actual packaged WebView2 application with temporary state."""
from pathlib import Path
import http.client
import json
import os
import subprocess
import sys
import tempfile
import time
root=Path(__file__).resolve().parents[1]
exe=(root/'dist_releases/7.19.0/MyPlyr/MyPlyr.exe').resolve()
state=Path(tempfile.mkdtemp(prefix='myplyr-719-native-'))
sub={'name':'اختبار محلي','user':'fixture','pass':'fixture','host':'fixture.invalid','hosts':['fixture.invalid']}
(state/'state.json').write_text(json.dumps({'iptv_subs':[sub],'iptv_active':0,'iptv_seed_v2':True,'iptv_host':'fixture.invalid','iptv_deleted_presets':['provider-a','world 8k'],'scoped_v1_done':True}),encoding='utf-8')
sys.path.insert(0,str(root))
from myplyr_downloads import _protect_url
download_dir=state/'Downloads';download_dir.mkdir()
metadata={'version':2,'jobs':[{'id':'123','url':_protect_url('https://fixture.invalid/series/fixture/fixture/1.mp4'),'audio_url':'','name':'fixture.mp4','height':0,'series':'','ep':'','engine':'direct','directory':str(download_dir),'status':'paused','done':0,'total':0,'http':{},'cancel_requested':False}]}
(state/'downloads.json').write_text(json.dumps(metadata),encoding='utf-8')
env=dict(os.environ,MYPLYR_STATE_DIR=str(state))
probe=http.client.HTTPConnection('127.0.0.1',8899,timeout=1)
try:
    probe.connect(); raise SystemExit('Port 8899 belongs to another process; did not launch test')
except OSError:pass
finally:probe.close()
process=subprocess.Popen([str(exe)],env=env,cwd=str(exe.parent),stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
try:
    token=None
    for attempt in range(60):
        if process.poll() is not None:raise RuntimeError('Packaged app exited during startup')
        try:
            c=http.client.HTTPConnection('127.0.0.1',8899,timeout=1)
            c.request('GET','/');r=c.getresponse();page=r.read().decode();cookie=r.getheader('Set-Cookie','');c.close()
            assert 'MyPlyr Desktop v7.19.0' in page
            token=cookie.split('myplyr_t=',1)[1].split(';',1)[0];break
        except (OSError,IndexError):time.sleep(.25)
    if not token:raise RuntimeError('Packaged app did not start local interface')
    def call(route,body):
        c=http.client.HTTPConnection('127.0.0.1',8899,timeout=10)
        c.request('POST',route,json.dumps(body).encode(),{'Content-Type':'application/json','X-MyPlyr-Token':token})
        r=c.getresponse();result=json.loads(r.read());c.close();assert r.status==200,result;return result
    downloads=call('/api/downloads_status',{})
    assert not downloads.get('warning') and downloads['items'][0]['status']=='paused'
    config=call('/api/app_update_config',{})
    assert config['ok'] and config['version']=='7.19.0'
    export=call('/api/backup_export',{'password':'smoke-password-719'})
    assert export['ok'] and export['bytes']>0
    preview=call('/api/backup_preview',{'password':'smoke-password-719','data':export['data']})
    assert preview['ok'] and preview['token']
    restored=call('/api/backup_restore',{'token':preview['token'],'mode':'merge'})
    assert restored['ok'] and restored['snapshot']
    cleanup=call('/api/clean_downloads',{'action':'preview','mode':'dupes'})
    assert cleanup['ok'] and cleanup['count']==0
    reminders=call('/api/epg_reminders',{'action':'list'})
    assert reminders['ok']
    c=http.client.HTTPConnection('127.0.0.1',8899,timeout=5)
    c.request('GET','/assets/hls.min.js');response=c.getresponse();body=response.read();c.close()
    assert response.status==200 and len(body)>100000
    gui_log=state/'logs'/'myplyr.log'
    for attempt in range(40):
        log=gui_log.read_text(encoding='utf-8') if gui_log.exists() else ''
        if 'window backend failed' in log:raise RuntimeError('Native WebView2 window failed')
        if 'Window created: MyPlyr Desktop v7.19.0' in log:break
        time.sleep(.25)
    else:raise RuntimeError('Native window startup was not confirmed')
    print(json.dumps({'download_url_encryption':True,'native_webview_window':True,'backup_restore':True,'packaged_startup':True,'version':config['version'],'backup_export_preview':True,'cleanup_preview':True,'epg_reminders':True,'bundled_hls':True,'state_isolated':True}))
finally:
    subprocess.run(['taskkill','/PID',str(process.pid),'/T','/F'],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,check=False)
    try:process.wait(timeout=5)
    except subprocess.TimeoutExpired:process.kill()
