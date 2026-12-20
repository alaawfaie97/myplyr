"""Synthetic UI verification server. Never reads user state or contacts a provider."""
from pathlib import Path
import base64
import os
import sys
import tempfile
import time
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
state_dir=Path(tempfile.mkdtemp(prefix='myplyr-719-smoke-'))
os.environ['MYPLYR_STATE_DIR']=str(state_dir)
import app
app.PORT=18919
fixture_sub={'name':'اشتراك تجريبي','user':'fixture','pass':'fixture','host':'fixture.invalid','hosts':['fixture.invalid']}
app._default_subs=lambda state:[fixture_sub]
app.save_state({'iptv_subs':[fixture_sub],'iptv_active':0,'iptv_seed_v2':True,'iptv_host':'fixture.invalid','iptv_user':'fixture','iptv_pass':'fixture','iptv_deleted_presets':['provider-a','world 8k'],'scoped_v1_done':True})
now=int(time.time())
def fixture(action,extra=None,timeout=20):
    if action.endswith('_categories'):
        return [{'category_id':'1','category_name':'عربي'},{'category_id':'2','category_name':'أفلام ومسلسلات'}]
    if action in ('get_live_streams','get_vod_streams','get_series'):
        return [{'stream_id':i+1,'series_id':i+1,'name':('أَحْمَد — الحلقة ' if i%2==0 else 'فيلم تجريبي ')+str(i+1),'category_id':str(1+i%2),'stream_icon':'','cover':'','tv_archive':1,'tv_archive_duration':3,'epg_channel_id':'fixture-'+str(i+1)} for i in range(617)]
    if action in ('get_short_epg','get_simple_data_table'):
        def entry(title,start,end):return {'title':base64.b64encode(title.encode()).decode(),'description':base64.b64encode('وصف برنامج تجريبي'.encode()).decode(),'start_timestamp':str(start),'stop_timestamp':str(end),'start':time.strftime('%Y-%m-%d %H:%M:%S',time.gmtime(start)),'end':time.strftime('%Y-%m-%d %H:%M:%S',time.gmtime(end))}
        return {'epg_listings':[entry('برنامج سابق',now-3600,now-120),entry('البرنامج الحالي',now-120,now+1800),entry('البرنامج القادم',now+1800,now+3600)]}
    return []
app.xtream_call=fixture
app.get_working_host=lambda force=False:'fixture.invalid'
app.get_suggest_data=lambda:{'ok':False}
server=app.QuietThreadingHTTPServer(('127.0.0.1',app.PORT),app.Handler)
print('SMOKE_URL=http://127.0.0.1:18919',flush=True)
try:server.serve_forever()
finally:server.server_close();app.downloader.shutdown()
