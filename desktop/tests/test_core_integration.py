import ast
import copy
import http.client
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import threading
import types
import unittest
from unittest.mock import patch, Mock


class CoreIntegrationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.temp = tempfile.TemporaryDirectory()
        cls.previous_state = os.environ.get('MYPLYR_STATE_DIR')
        os.environ['MYPLYR_STATE_DIR'] = cls.temp.name
        previous_hook, previous_thread_hook = sys.excepthook, threading.excepthook
        spec = importlib.util.spec_from_file_location('_myplyr_test_app', Path(__file__).resolve().parents[1] / 'app.py')
        cls.app = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(cls.app)
        sys.excepthook, threading.excepthook = previous_hook, previous_thread_hook
        cls.server = cls.app.QuietThreadingHTTPServer(('127.0.0.1', 0), cls.app.Handler)
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown(); cls.server.server_close(); cls.thread.join(timeout=3)
        cls.app.downloader.shutdown()
        for handler in list(cls.app.logger.handlers):
            handler.close(); cls.app.logger.removeHandler(handler)
        if cls.previous_state is None: os.environ.pop('MYPLYR_STATE_DIR', None)
        else: os.environ['MYPLYR_STATE_DIR'] = cls.previous_state
        cls.temp.cleanup()

    def setUp(self):
        self.app._api_cache.clear()
        self.sub = {'name':'اختبار','host':'fixture.invalid','hosts':['fixture.invalid','mirror.invalid'],'user':'fixture-user','pass':'fixture-password'}

    def request(self, method, path, body=None, authorized=True):
        client = http.client.HTTPConnection('127.0.0.1', self.server.server_address[1], timeout=8)
        headers = {'Content-Type':'application/json'}
        if authorized: headers['X-MyPlyr-Token'] = self.app.API_TOKEN
        client.request(method,path,body=None if body is None else json.dumps(body).encode(),headers=headers)
        response=client.getresponse(); status=response.status; data=response.read(); client.close()
        return status,data

    def test_assets_and_request_auth_validation(self):
        status,data=self.request('GET','/assets/update-upgrades.js')
        self.assertEqual(status,200); self.assertIn(b'appUpdateSource',data)
        self.assertEqual(self.request('GET','/assets/../app.py')[0],404)
        self.assertEqual(self.request('POST','/api/app_update_config',{},False)[0],401)
        self.assertEqual(self.request('POST','/api/app_update_config',[])[0],400)
        status,data=self.request('POST','/api/app_update_config',{})
        self.assertEqual(status,200); self.assertEqual(json.loads(data)['version'],self.app.APP_VERSION)

    def test_cleanup_dispatches_to_preview_before_any_legacy_action(self):
        with patch.object(self.app.myplyr_cleanup,'handle_api',return_value={'ok':True,'preview_only':True}) as handler:
            status,data=self.request('POST','/api/clean_downloads',{'mode':'dupes'})
        self.assertEqual(status,200); self.assertTrue(json.loads(data)['preview_only'])
        self.assertEqual(handler.call_args.args[0],'/api/clean_downloads')

    def test_cache_identity_changes_with_credentials_not_mirror_selection(self):
        first=self.app._account_cache_scope(self.sub)
        self.assertEqual(first,self.app._account_cache_scope(dict(self.sub,host='mirror.invalid')))
        self.assertNotEqual(first,self.app._account_cache_scope(dict(self.sub,user='other')))
        self.assertNotEqual(first,self.app._account_cache_scope(dict(self.sub,**{'pass':'other'})))

    def test_epg_has_bounded_retry_path_and_uses_captured_credentials(self):
        with patch.object(self.app,'active_sub',return_value=self.sub), patch.object(self.app,'_fetch_json',side_effect=TimeoutError) as fetch, patch.object(self.app,'get_working_host',side_effect=AssertionError('must not probe all mirrors')):
            result=self.app.xtream_call('get_simple_data_table',{'stream_id':'1'},timeout=8)
        self.assertIn('error',result); self.assertEqual(fetch.call_count,1)
        self.assertLessEqual(fetch.call_args.kwargs['timeout'],4)
        self.assertIn('username=fixture-user',fetch.call_args.args[0])

    def test_archive_uses_opaque_account_bound_tokens(self):
        source='https://fixture.invalid/timeshift/user/password/60/2026-11-19:10-00/1.ts'
        with patch.object(self.app,'active_sub',return_value=self.sub):
            result=self.app.epg_start_archive(source)
            self.assertNotIn('password',result['url'])
            token=result['url'].split('/')[-1]
            self.assertEqual(self.app._resolve_epg_media(token),source)
        with patch.object(self.app,'active_sub',return_value=dict(self.sub,user='other')):
            self.assertIsNone(self.app._resolve_epg_media(token))
        self.assertIsNone(self.app._resolve_epg_media('../bad'))

    def test_remux_actually_streams_bytes_and_skips_archive_probe(self):
        body=io.BytesIO()
        request=types.SimpleNamespace(wfile=body,send_response=Mock(),send_header=Mock(),end_headers=Mock(),send_error=Mock(),_json=Mock())
        process=Mock(); process.stdout=io.BytesIO(b'fragmented-mp4-payload'); process.poll.return_value=0
        with patch.object(self.app,'find_ffmpeg',return_value='ffmpeg'), patch.object(self.app,'_source_vcodec',side_effect=AssertionError('archive opens one source connection')), patch.object(self.app.subprocess,'Popen',return_value=process):
            self.app.Handler.serve_remux(request,'https://fixture.invalid/1.ts',known_ts=True)
        self.assertEqual(body.getvalue(),b'fragmented-mp4-payload')
        request.send_response.assert_called_once_with(200)

    def test_completed_download_uses_original_directory(self):
        folder=Path(self.temp.name)/'old-folder'; folder.mkdir(exist_ok=True)
        media=folder/'episode.mp4'; media.write_bytes(b'media')
        job=types.SimpleNamespace(status='done',directory=str(folder))
        downloader=types.SimpleNamespace(_lock=threading.RLock(),jobs={'123':job},final_path=lambda item:str(media))
        request=types.SimpleNamespace(send_error=Mock(),_serve_path_ranged=Mock())
        with patch.object(self.app,'downloader',downloader):
            self.app.Handler.serve_download_job(request,'123')
        request._serve_path_ranged.assert_called_once_with(str(media),'video/mp4')

    def test_restored_catalog_drops_inflight_results(self):
        parsed=ast.parse(Path(self.app.__file__).read_text(encoding='utf-8'))
        page=ast.literal_eval(next(n.value for n in parsed.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='PAGE' for t in n.targets)))
        function=page[page.index('async function ensureData(kind){'):page.index('function renderCats(kind){')]
        js="""const vm=require('vm');const assert=require('assert');let complete;
const context={DATA:{live:[],movies:[],series:[]},CATS:{live:[],movies:[],series:[]},catalogEpoch:0,toast(){},api(){return new Promise(r=>{complete=r;});}};
vm.createContext(context);vm.runInContext(FUNCTION,context);
const pending=context.ensureData('movies');context.catalogEpoch++;
complete({items:[{id:1,name:'stale'}],categories:[]});
pending.then(()=>{assert.strictEqual(context.DATA.movies.length,0);console.log('stale catalog rejected');}).catch(e=>{console.error(e);process.exitCode=1;});
""".replace('FUNCTION',json.dumps(function))
        node=shutil.which('node')
        self.assertIsNotNone(node,'Node is required to verify JavaScript flow')
        result=subprocess.run([node,'-e',js],capture_output=True,text=True,timeout=10)
        self.assertEqual(result.returncode,0,result.stderr)
        self.assertIn('stale catalog rejected',result.stdout)


if __name__=='__main__':unittest.main()
