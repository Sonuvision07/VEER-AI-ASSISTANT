import json
import os
import shutil
import socket
import subprocess
import tempfile
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

import veer_sync as vs

ROOT = Path(__file__).resolve().parent.parent
VECTORS = json.loads((Path(__file__).parent / "sync_vectors.json").read_text(encoding="utf-8"))
NODE = shutil.which("node")


class VectorTest(unittest.TestCase):
    def test_vector_files_are_identical_on_every_platform(self):
        server = (ROOT / "cloud" / "vectors.json").read_text(encoding="utf-8")
        self.assertEqual(server, (Path(__file__).parent / "sync_vectors.json").read_text(encoding="utf-8"))
        self.assertEqual(server, (ROOT / "app" / "src" / "test" / "resources" / "sync-vectors.json").read_text(encoding="utf-8"))

    def test_key_cipher_and_ids_match_the_other_platforms(self):
        k = VECTORS["key"]
        key = vs.derive_key(k["passphrase"], k["account"])
        self.assertEqual(key.hex(), k["keyHex"])
        c = VECTORS["cipher"]
        self.assertEqual(vs.open_blob(key, c["id"], c["kind"], c["blob"]), json.loads(c["plain"]))
        self.assertEqual(vs.seal(key, c["id"], c["kind"], json.loads(c["plain"]), nonce=bytes.fromhex(c["nonceHex"])), c["blob"])
        self.assertIsNone(vs.open_blob(key, "other-id", c["kind"], c["blob"]))  # moved to another item: refused
        self.assertIsNone(vs.open_blob(vs.derive_key("wrong", k["account"]), c["id"], c["kind"], c["blob"]))
        self.assertIsNone(vs.open_blob(key, c["id"], c["kind"], "not base64 !!"))
        for i in VECTORS["ids"]:
            if i["kind"] == "note":
                self.assertEqual(vs.item_id("note", i["project"], i["text"]), i["id"])

    def test_merge_rule_matches_the_vectors(self):
        for c in VECTORS["merge"]:
            self.assertEqual(vs.wins(c["a"], c["b"]), c["aWins"], c["name"])


class OfflineTest(unittest.TestCase):
    def make(self, opener):
        tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, tmp, True)
        (tmp / "notes.txt").write_text("09 Dec 10:00 | doodh lana\n", encoding="utf-8")
        engine = vs.SyncEngine(vs.NotesAdapter(tmp), vs.CloudClient("http://x", "t", "pc", opener=opener), b"k" * 32, tmp / "state.json")
        return engine, tmp

    def test_no_internet_changes_nothing_and_does_not_raise(self):
        def down(req, timeout=0):
            raise urllib.error.URLError("no internet")
        engine, tmp = self.make(down)
        self.assertTrue(engine.try_sync().startswith("offline"))
        self.assertFalse((tmp / "state.json").exists())
        self.assertEqual((tmp / "notes.txt").read_text(encoding="utf-8"), "09 Dec 10:00 | doodh lana\n")
        # local notes still work with no sync at all
        vs.run_task("note", "chai", tmp, lambda: "ok", lambda q: "")
        self.assertIn("chai", (tmp / "notes.txt").read_text(encoding="utf-8"))

    def test_a_refusing_server_is_reported_not_raised(self):
        def refuse(req, timeout=0):
            raise urllib.error.HTTPError("http://x", 401, "no", {}, None)
        engine, _ = self.make(refuse)
        self.assertIn("refused", engine.try_sync())

    def test_only_four_remote_task_kinds_run(self):
        tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, tmp, True)
        for bad in ("run", "shutdown", "open", "app", "code", "module_deploy"):
            self.assertFalse(vs.run_task(bad, "x", tmp, lambda: "s", lambda q: "f")[0], bad)
        self.assertEqual(vs.run_task("status", "", tmp, lambda: "PC fine", lambda q: "")[1], "PC fine")
        self.assertEqual(vs.run_task("find", "gst", tmp, lambda: "", lambda q: "found " + q)[1], "found gst")

    def test_config_must_be_complete(self):
        self.assertIsNone(vs.from_config({}, Path("."), Path(".")))
        self.assertIsNone(vs.from_config({"url": "u", "token": "t", "device": "x", "passphrase": "p"}, Path("."), Path(".")))
        self.assertIsNotNone(vs.from_config({"url": "http://h", "token": "t", "device": "pc", "passphrase": "p"}, Path("."), Path(".")))


@unittest.skipUnless(NODE, "Node.js is needed for the real server test")
class RealServerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = tempfile.mkdtemp()
        env = dict(os.environ, VEER_DATA=cls.data)
        cls.tokens = {}
        for name in ("phone", "pc"):
            r = subprocess.run([NODE, str(ROOT / "cloud" / "server.js"), "add-device", name], capture_output=True, text=True, env=env, check=True)
            cls.tokens[name] = r.stdout.strip().splitlines()[-1]
        with socket.socket() as s:
            s.bind(("127.0.0.1", 0))
            cls.port = s.getsockname()[1]
        cls.proc = subprocess.Popen([NODE, str(ROOT / "cloud" / "server.js")], env=dict(env, PORT=str(cls.port), HOST="127.0.0.1"), stdout=subprocess.DEVNULL)
        for _ in range(60):
            try:
                urllib.request.urlopen(f"http://127.0.0.1:{cls.port}/health", timeout=1).read()
                break
            except OSError:
                time.sleep(0.2)

    @classmethod
    def tearDownClass(cls):
        cls.proc.terminate()
        cls.proc.wait(10)
        shutil.rmtree(cls.data, ignore_errors=True)

    def device(self, name, passphrase="correct horse"):
        tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, tmp, True)
        client = vs.CloudClient(f"http://127.0.0.1:{self.port}", self.tokens[name], name)
        return vs.SyncEngine(vs.NotesAdapter(tmp), client, vs.derive_key(passphrase, "me"), tmp / "state.json"), tmp

    def test_two_devices_converge_with_edits_and_deletes(self):
        a, ta = self.device("pc")
        b, tb = self.device("phone")
        (ta / "notes.txt").write_text("09 Dec 10:00 | doodh lana\n09 Dec 10:01 | gst bharna\n", encoding="utf-8")
        self.assertIn("sent 2", a.sync_once())
        self.assertIn("received", b.sync_once())
        a.sync_once()
        self.assertEqual(sorted(vs.NotesAdapter(tb).snapshot()), sorted(vs.NotesAdapter(ta).snapshot()))
        self.assertIn("gst bharna", (tb / "notes.txt").read_text(encoding="utf-8"))
        lines = [l for l in (tb / "notes.txt").read_text(encoding="utf-8").splitlines() if "doodh" not in l]
        (tb / "notes.txt").write_text("".join(l + "\n" for l in lines), encoding="utf-8")
        b.sync_once()
        a.sync_once()
        self.assertNotIn("doodh", (ta / "notes.txt").read_text(encoding="utf-8"))
        self.assertIn("gst", (ta / "notes.txt").read_text(encoding="utf-8"))
        self.assertIn("sent 0, received 0", a.sync_once())

    def test_a_wrong_passphrase_never_reads_or_applies_anything(self):
        a, ta = self.device("pc", "right")
        (ta / "notes.txt").write_text("09 Dec 10:00 | private thing\n", encoding="utf-8")
        a.sync_once()
        thief, tt = self.device("phone", "wrong")
        self.assertIn("received 0", thief.sync_once())
        self.assertFalse((tt / "notes.txt").exists() and "private" in (tt / "notes.txt").read_text(encoding="utf-8"))

    def test_server_holds_only_ciphertext(self):
        a, ta = self.device("pc")
        (ta / "notes.txt").write_text("09 Dec 10:00 | very secret sentence\n", encoding="utf-8")
        a.sync_once()
        self.assertNotIn("very secret sentence", (Path(self.data) / "store.json").read_text(encoding="utf-8"))

    def test_a_task_from_the_phone_runs_on_the_pc_and_the_result_returns_encrypted(self):
        pc, tpc = self.device("pc")
        phone, _ = self.device("phone")
        made = phone.client.call("POST", "/tasks", {"to": "pc", "kind": "note", "blob": vs.seal(phone.key, vs.TASK_AAD, "note", {"text": "doodh lana"})})
        seen = []

        def handler(kind, text):
            seen.append((kind, text))
            return vs.run_task(kind, text, tpc, lambda: "fine", lambda q: "")
        self.assertEqual(vs.poll_tasks(pc.client, pc.key, handler), 1)
        self.assertEqual(seen, [("note", "doodh lana")])
        self.assertIn("doodh lana", (tpc / "notes.txt").read_text(encoding="utf-8"))
        done = phone.client.call("GET", "/tasks/" + made["id"])
        self.assertEqual(done["state"], "done")
        self.assertTrue(done["ok"])
        self.assertEqual(vs.open_blob(phone.key, vs.RESULT_AAD, "result", done["result"]), {"text": "note saved on the PC"})
        self.assertNotIn("doodh", json.dumps(done))
        self.assertEqual(vs.poll_tasks(pc.client, pc.key, handler), 0)

    def test_a_task_sealed_with_another_passphrase_is_not_run(self):
        pc, _ = self.device("pc")
        phone, _ = self.device("phone", "other passphrase")
        phone.client.call("POST", "/tasks", {"to": "pc", "kind": "note", "blob": vs.seal(phone.key, vs.TASK_AAD, "note", {"text": "evil"})})
        ran = []
        vs.poll_tasks(pc.client, pc.key, lambda k, t: ran.append(k) or (True, ""))
        self.assertEqual(ran, [])


if __name__ == "__main__":
    unittest.main()
