"""Isolated cleanup and catalog regression tests; never imports the application."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import threading
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import myplyr_cleanup as cleanup


class FakeDownloader:
    def __init__(self):
        self._lock = threading.RLock()
        self.jobs = {}
        self.paths = set()

    def protected_paths(self):
        with self._lock:
            return set(self.paths)


class CleanupTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="myplyr-cleanup-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "downloads"
        self.root.mkdir()
        self.downloader = FakeDownloader()
        self.ctx = {"get_downloads_dir": lambda: str(self.root), "downloader": self.downloader}
        cleanup._PREVIEWS.clear()
        self.trash = patch.object(cleanup, "_send2trash", None)
        self.trash.start()
        self.addCleanup(self.trash.stop)

    def file(self, name, data=b"sample"):
        path = self.root / name
        path.write_bytes(data)
        return path

    def preview(self, mode="incomplete"):
        response = cleanup.handle_api("/api/clean_downloads", {"action": "preview", "mode": mode}, self.ctx)
        self.assertTrue(response["ok"], response)
        return response

    def apply(self, preview):
        return cleanup.handle_api("/api/clean_downloads", {"action": "apply", "token": preview["token"]}, self.ctx)

    def test_preview_does_not_mutate_and_apply_is_reversible(self):
        original = self.file("orphan.part", b"the whole file")
        preview = self.preview()
        self.assertEqual(preview["count"], 1)
        self.assertEqual(preview["bytes"], len(b"the whole file"))
        self.assertTrue(original.exists())
        response = self.apply(preview)
        self.assertEqual((response["count"], response["quarantined"], response["freed"]), (1, 1, 0))
        self.assertFalse(original.exists())
        folder = Path(response["quarantine_dir"])
        self.assertEqual((folder / original.name).read_bytes(), b"the whole file")
        manifest = next(folder.glob("*.restore.json"))
        self.assertEqual(json.loads(manifest.read_text(encoding="utf-8"))["original_name"], original.name)
        os.replace(folder / original.name, original)
        self.assertEqual(original.read_bytes(), b"the whole file")

    def test_full_hash_rejects_same_prefix_different_tail(self):
        prefix = b"a" * 65536
        self.file("a.mp4", prefix + b"tail one")
        self.file("b.mp4", prefix + b"tail two")
        self.assertEqual(self.preview("dupes")["count"], 0)

    def test_duplicate_keeps_one_and_quarantines_only_identical_content(self):
        content = b"complete-content" * 10000
        self.file("a.mp4", content)
        self.file("long-copy.mp4", content)
        self.file("distinct.mp4", b"x" * len(content))
        preview = self.preview("dupes")
        self.assertEqual(preview["files"], [{"name": "long-copy.mp4", "size": len(content), "keep": "a.mp4"}])
        response = self.apply(preview)
        self.assertEqual(response["count"], 1)
        self.assertTrue((self.root / "a.mp4").exists())
        self.assertTrue((self.root / "distinct.mp4").exists())

    def test_running_paused_and_error_paths_are_all_protected(self):
        for name in ("running.part", "paused.part", "error.part", ".myplyr-100.f137.mp4.part"):
            self.downloader.paths.add(str(self.file(name)))
        self.file("orphan.tmp")
        preview = self.preview()
        self.assertEqual([item["name"] for item in preview["files"]], ["orphan.tmp"])
        self.assertEqual(preview["protected_count"], 4)
        self.assertEqual(self.apply(preview)["count"], 1)
        self.assertTrue(all(Path(p).exists() for p in self.downloader.paths))

    def test_old_job_model_protects_paused_files(self):
        paused = self.file("paused.mp4.part")
        self.ctx["downloader"] = SimpleNamespace(_lock=threading.Lock(), jobs={
            "1": SimpleNamespace(name="paused.mp4", status="paused", directory=str(self.root))})
        self.assertEqual(self.preview()["count"], 0)
        self.assertTrue(paused.exists())

    def test_orphaned_new_downloader_work_files_are_candidates(self):
        self.file(".myplyr-123.merged.mp4")
        self.file(".myplyr-123.f140.m4a.part-Frag8")
        self.file("complete.mp4")
        self.assertEqual(self.preview()["count"], 2)

    def test_job_started_after_preview_is_rechecked(self):
        partial = self.file("newly-protected.part")
        preview = self.preview()
        self.downloader.paths.add(str(partial))
        response = self.apply(preview)
        self.assertEqual((response["count"], response["skipped_count"]), (0, 1))
        self.assertTrue(partial.exists())

    def test_file_changed_since_preview_is_not_moved(self):
        partial = self.file("orphan.part", b"before")
        preview = self.preview()
        partial.write_bytes(b"after!")
        response = self.apply(preview)
        self.assertEqual((response["count"], response["skipped_count"]), (0, 1))
        self.assertEqual(partial.read_bytes(), b"after!")

    def test_keeper_changed_or_removed_prevents_duplicate_removal(self):
        keeper = self.file("a.mp4", b"identical")
        duplicate = self.file("duplicate.mp4", b"identical")
        preview = self.preview("dupes")
        keeper.write_bytes(b"different")
        self.assertEqual(self.apply(preview)["count"], 0)
        self.assertTrue(duplicate.exists())
        keeper.write_bytes(b"identical")
        preview = self.preview("dupes")
        keeper.unlink()
        self.assertEqual(self.apply(preview)["count"], 0)
        self.assertTrue(duplicate.exists())

    def test_token_is_one_use_and_expires(self):
        self.file("orphan.part")
        preview = self.preview()
        cleanup._PREVIEWS[preview["token"]]["expires"] = 0
        self.assertFalse(self.apply(preview)["ok"])
        preview = self.preview()
        self.assertTrue(self.apply(preview)["ok"])
        self.assertFalse(self.apply(preview)["ok"])

    def test_directory_change_invalidates_token(self):
        original = self.file("orphan.part")
        preview = self.preview()
        self.root = Path(self.temp.name) / "other"
        self.root.mkdir()
        self.assertFalse(self.apply(preview)["ok"])
        self.assertTrue(original.exists())

    def test_recycle_bin_adapter_is_used_under_downloader_lock(self):
        source = self.file("orphan.part")
        preview = self.preview()
        recycled = Path(self.temp.name) / "fake-recycle.part"
        def recycle(path):
            self.assertTrue(self.downloader._lock._is_owned())
            os.replace(path, recycled)
        with patch.object(cleanup, "_send2trash", recycle):
            response = self.apply(preview)
        self.assertEqual((response["count"], response["trashed"], response["quarantined"]), (1, 1, 0))
        self.assertFalse(source.exists())
        self.assertTrue(recycled.exists())

    def test_recycle_bin_failure_falls_back_to_quarantine(self):
        self.file("orphan.part")
        preview = self.preview()
        with patch.object(cleanup, "_send2trash", side_effect=OSError("unavailable")):
            response = self.apply(preview)
        self.assertEqual(response["quarantined"], 1)
        self.assertTrue((Path(response["quarantine_dir"]) / "orphan.part").exists())

    def test_nested_files_are_not_recursed(self):
        folder = self.root / "nested"
        folder.mkdir()
        (folder / "orphan.part").write_bytes(b"leave me")
        self.assertEqual(self.preview()["count"], 0)

    def test_symlinks_and_outside_files_are_not_touched(self):
        outside = Path(self.temp.name) / "outside.part"
        outside.write_bytes(b"outside")
        link = self.root / "link.part"
        try:
            link.symlink_to(outside)
        except OSError as error:
            self.skipTest("Symlink creation is unavailable: " + str(error))
        self.assertEqual(self.preview()["count"], 0)
        self.assertEqual(outside.read_bytes(), b"outside")
        self.assertTrue(link.is_symlink())

    def test_link_swapped_in_after_preview_is_not_moved(self):
        source = self.file("orphan.part")
        preview = self.preview()
        outside = Path(self.temp.name) / "outside.bin"
        outside.write_bytes(b"outside")
        source.unlink()
        try:
            source.symlink_to(outside)
        except OSError as error:
            self.skipTest("Symlink creation is unavailable: " + str(error))
        response = self.apply(preview)
        self.assertEqual((response["count"], response["skipped_count"]), (0, 1))
        self.assertTrue(source.is_symlink())
        self.assertEqual(outside.read_bytes(), b"outside")

    def test_quarantine_link_is_rejected_without_writing_outside(self):
        source = self.file("orphan.part")
        outside = Path(self.temp.name) / "outside-folder"
        outside.mkdir()
        try:
            (self.root / cleanup._QUARANTINE).symlink_to(outside, target_is_directory=True)
        except OSError as error:
            self.skipTest("Symlink creation is unavailable: " + str(error))
        response = self.apply(self.preview())
        self.assertEqual(response["count"], 0)
        self.assertTrue(source.exists())
        self.assertFalse(list(outside.iterdir()))

    def test_reparse_attribute_is_rejected(self):
        info = SimpleNamespace(st_mode=0o100644, st_file_attributes=1024)
        self.assertTrue(cleanup._reparse(info))

    def test_scan_budget_does_not_issue_partial_preview(self):
        self.file("a.mp4", b"matching")
        self.file("b.mp4", b"matching")
        with patch.object(cleanup, "_MAX_HASH_BYTES", 2):
            response = cleanup.handle_api("/api/clean_downloads", {"mode": "dupes"}, self.ctx)
        self.assertFalse(response["ok"])
        self.assertFalse(cleanup._PREVIEWS)
        self.assertTrue((self.root / "a.mp4").exists())

    def test_protection_failure_fails_closed(self):
        self.file("orphan.part")
        with patch.object(self.downloader, "protected_paths", side_effect=RuntimeError("unavailable")):
            response = cleanup.handle_api("/api/clean_downloads", {}, self.ctx)
        self.assertFalse(response["ok"])
        self.assertFalse(cleanup._PREVIEWS)

    def test_request_validation_and_unrelated_routes(self):
        self.assertIsNone(cleanup.handle_api("/api/unrelated", {}, self.ctx))
        for body in ([], {"mode": "all"}, {"action": "delete"}, {"action": "apply", "token": "../file"}):
            self.assertFalse(cleanup.handle_api("/api/clean_downloads", body, self.ctx)["ok"])


# Minimal DOM adapter executes the actual extension without an HTTP server. It
# checks catalog behavior, leaving actual WebView layout to root's browser pass.
CATALOG_CHECK = r"""
const assert = require('assert/strict');
const fs = require('fs');
const vm = require('vm');
const elements = new Map();
const created = [];
const events = new Map();
class Element {
  constructor(tag='div') {
    this.tagName=tag.toUpperCase(); this.children=[]; this.style={}; this.attributes={};
    this.value=''; this.textContent=''; this.hidden=false; this.disabled=false;
    this.isConnected=true; created.push(this);
  }
  appendChild(child) {
    if(child.fragment) this.children.push(...child.children); else this.children.push(child);
    if(this.tagName==='SELECT' && this.children.length===1) this.value=child.value;
    return child;
  }
  append(...children) {children.forEach(child=>this.appendChild(child));}
  replaceChildren(...children) {this.children=[]; this.append(...children);}
  before() {} after() {}
  setAttribute(key,value) {this.attributes[key]=value;}
  removeAttribute(key) {delete this.attributes[key];}
  querySelectorAll() {return [];}
  focus() {} remove() {this.isConnected=false;}
}
for(const kind of ['Live','Movies','Series']) {
  elements.set('q'+kind,new Element('input'));
  elements.set(kind.toLowerCase()+'Grid',new Element());
}
elements.set('liveCats',new Element());
elements.set('movieCats',new Element());
elements.set('seriesCats',new Element());
const context={console,Intl,setTimeout,clearTimeout,requestAnimationFrame:cb=>setImmediate(cb),
  window:{addEventListener:(name,listener)=>events.set(name,listener)},
  document:{createElement:tag=>new Element(tag),createDocumentFragment:()=>Object.assign(new Element(),{fragment:true}),
    querySelectorAll:()=>[],addEventListener(){},removeEventListener(){},body:new Element()},
  $:id=>elements.get(id),DATA:{live:[],movies:[],series:[]},CATS:{live:[],movies:[],series:[]},
  catSel:{live:'',movies:'',series:''},card:(item,kind)=>Object.assign(new Element(),{item,kind}),
  renderLive(){},renderMovies(){},renderSeries(){},renderCats(){},cleanDownloads(){},
  resetIptvData(){this.DATA={live:[],movies:[],series:[]};for(const kind of ['live','movies','series'])elements.get(kind+'Grid').replaceChildren();},
  toast(){},api:async()=>({ok:true,count:0}),pollDl:async()=>{}};
vm.createContext(context);
vm.runInContext(fs.readFileSync(process.argv[1],'utf8'),context);
(async()=>{
  context.DATA.movies=Array.from({length:617},(_,id)=>({id,name:'Movie '+id,cat:'1'}));
  await context.renderMovies();
  const grid=elements.get('moviesGrid');
  const buttons=created.filter(element=>element.className==='btn ghost library-more');
  const movieMore=buttons[1];
  assert.equal(grid.children.length,120,'initial page renders 120 cards');
  assert.equal(movieMore.hidden,false);
  for(let page=0;page<5;page++)await movieMore.onclick();
  assert.equal(grid.children.length,617,'all results beyond old 400 stop are reachable');
  assert.equal(grid.children[616].item.id,616);
  assert.equal(movieMore.hidden,true);
  context.DATA.movies=[{id:1,name:'أَلْفــيلم ١٢',cat:'1'},{id:2,name:'المسلسل 12',cat:'2'}];
  elements.get('qMovies').value='الفيلم   12';
  await context.renderMovies();
  assert.equal(grid.children.length,1,'Arabic marks, tatweel, alef and digits normalize');
  assert.equal(grid.children[0].item.id,1);
  elements.get('qMovies').value='';
  context.catSel.movies='2';
  await context.renderMovies();
  assert.equal(grid.children.length,1);
  assert.equal(grid.children[0].item.id,2,'category filter remains scoped');
  context.CATS.movies=[{id:'2',name:'القسم'}];
  context.renderCats('movies');
  assert.equal(elements.get('movieCats').children.length,2,'movie category DOM mismatch is fixed');
  context.catSel.movies='';
  context.DATA.movies=[{id:10,name:'Movie 10'},{id:2,name:'Movie 2'},{id:1,name:'Movie 1'}];
  const sort=created.filter(element=>element.tagName==='SELECT')[1];
  sort.value='asc';await context.renderMovies();
  assert.deepEqual(grid.children.map(node=>node.item.id),[1,2,10],'natural ascending sort');
  sort.value='desc';await context.renderMovies();
  assert.deepEqual(grid.children.map(node=>node.item.id),[10,2,1],'descending sort');
  sort.value='source';
  context.DATA.movies=Array.from({length:5000},(_,id)=>({id,name:'Old '+id}));
  const pending=context.renderMovies();
  context.DATA.movies=[{id:99,name:'Fresh'}];
  await context.renderMovies();await pending;
  assert.equal(grid.children.length,1,'stale async scan cannot overwrite new source');
  assert.equal(grid.children[0].item.id,99);
  context.resetIptvData();
  assert.equal(grid.children.length,0);
  assert.equal(movieMore.hidden,true);
  let providerCalls=0;
  context.api=()=>{providerCalls++;throw new Error('Restore must not call providers');};
  context.resetIptvData=()=>{throw new Error('Restore must not invoke EPG reset wrappers');};
  context.DATA.movies=Array.from({length:5000},(_,id)=>({id,name:'Old '+id}));
  context.DATA.live=[{id:1,name:'Old live'}];
  context.CATS.movies=[{id:'2',name:'Old category'}];
  context.catSel.movies='';
  const beforeRestore=context.renderMovies();
  events.get('myplyr:backup-restored')();
  await beforeRestore;
  assert.equal(context.DATA.movies.length,0,'restore clears catalog data');
  assert.equal(context.DATA.live.length,0,'restore clears live data');
  assert.equal(context.CATS.movies.length,0,'restore clears category data');
  assert.equal(context.catSel.movies,'');
  assert.equal(grid.children.length,0,'in-flight render cannot repopulate restored catalog');
  assert.equal(elements.get('movieCats').children.length,0);
  assert.equal(movieMore.hidden,true);
  assert.equal(providerCalls,0,'restore is local and never contacts a provider');
  const calls=[];
  context.api=async(path,body)=>{
    calls.push({path,body});
    return body.action==='preview'
      ? {ok:true,count:1,bytes:10,token:'preview-token',files:[{name:'copy.mp4',size:10,keep:'a.mp4'}],protected_count:2,skipped_count:0}
      : {ok:true,count:1,bytes:10,trashed:1,quarantined:0,skipped_count:0};
  };
  let cleaning=context.cleanDownloads('dupes');
  await new Promise(setImmediate);
  assert.equal(calls.length,1,'preview is the only request before confirmation');
  created.filter(element=>element.textContent==='إلغاء').at(-1).onclick();
  await cleaning;
  assert.equal(calls.length,1,'cancel never invokes apply');
  cleaning=context.cleanDownloads('dupes');
  await new Promise(setImmediate);
  created.filter(element=>element.textContent.startsWith('تأكيد نقل')).at(-1).onclick();
  await cleaning;
  assert.equal(calls.length,3);
  assert.equal(calls[2].body.action,'apply');
  assert.equal(calls[2].body.token,'preview-token','apply uses only server preview token');
  console.log('Catalog checks passed: 617 reachable cards, normalized Arabic, sorting, stale scan cancellation, cleanup confirmation.');
})().catch(error=>{console.error(error);process.exitCode=1;});
"""


class CatalogTests(unittest.TestCase):
    def test_catalog_extension_with_synthetic_data(self):
        node = os.environ.get("MYPlyr_TEST_NODE") or shutil.which("node")
        if not node:
            self.skipTest("Set MYPlyr_TEST_NODE to run JavaScript catalog checks")
        source = Path(__file__).resolve().parents[1] / "assets" / "library-upgrades.js"
        result = subprocess.run([node, "-e", CATALOG_CHECK, str(source)],
                                capture_output=True, text=True, encoding="utf-8", timeout=20)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
