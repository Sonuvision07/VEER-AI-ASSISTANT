import json
import tempfile
import unittest
from pathlib import Path

import veer_modules as vm
from veer_telegram_pc import Config, Controller

GOOD_CODE = '''
def total(amount, rate=18):
    return round(amount * (1 + rate / 100), 2)

def average(numbers):
    return sum(numbers) / len(numbers)
'''
GOOD_TESTS = '''
import unittest
from module import total, average

class T(unittest.TestCase):
    def test_total(self):
        self.assertEqual(total(1000), 1180.0)
    def test_rate(self):
        self.assertEqual(total(100, 5), 105.0)
    def test_average(self):
        self.assertEqual(average([2, 4]), 3)
'''
SPEC = {"name": "gst_calc", "purpose": "GST totals", "functions": [{"name": "total", "args": "amount, rate", "returns": "number"}]}


def fake_llm(code=GOOD_CODE, tests=GOOD_TESTS, spec=SPEC, codes=None):
    """Answers each stage; [codes] is a list of (code, tests) for successive attempts."""
    queue = list(codes or [(code, tests)])
    calls = []

    def llm(prompt):
        calls.append(prompt[:30])
        if prompt.startswith("A user wants"):
            return json.dumps(spec)
        if prompt.startswith("Design this"):
            return json.dumps({"design": "one file, two pure functions", "edge_cases": [], "tests_to_write": []})
        c, t = queue.pop(0) if len(queue) > 1 else queue[0]
        return json.dumps({"code": c, "tests": t})
    llm.calls = calls
    return llm


class ScanTest(unittest.TestCase):
    def test_safe_code_passes(self):
        self.assertEqual(vm.scan(GOOD_CODE), [])
        self.assertEqual(vm.scan(GOOD_TESTS, is_test=True), [])

    def test_dangerous_code_is_blocked(self):
        for bad in ("import os", "import subprocess", "from socket import socket", "import requests", "from . import x",
                    "open('x')", "eval('1')", "exec('1')", "__import__('os')", "x = getattr(1, 'a')",
                    "().__class__.__bases__", "import operator", "compile('1','a','exec')", "print(__builtins__)"):
            self.assertTrue(vm.scan(bad), bad)
        self.assertTrue(vm.scan("def f(:"))
        self.assertTrue(vm.scan("x = 1\n" * 20000))
        # the module under test may only be imported by tests
        self.assertTrue(vm.scan("from module import x"))
        self.assertEqual(vm.scan("class A:\n    def __init__(self):\n        super().__init__()\n"), [])


class BuildTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.ws = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def builder(self, llm):
        return vm.ModuleBuilder(self.ws, llm)

    def test_good_module_passes_every_stage_and_is_not_live(self):
        b = self.builder(fake_llm())
        r = b.new("gst calculator")
        self.assertTrue(r.ready, r.text())
        names = [s.name for s in r.stages]
        self.assertEqual(names, ["requirement", "architecture", "code generation", "security scan", "sandbox build", "automated tests", "performance test"])
        self.assertIn("gst_calc: not live", b.list())
        self.assertEqual(b.run("gst_calc", "total", '{"amount": 100}'), "'gst_calc' is not live. Deploy it first.")

    def test_unclear_request_is_refused(self):
        r = self.builder(fake_llm(spec={"name": "X", "functions": []})).new("do something")
        self.assertFalse(r.ready)
        self.assertEqual(r.stages[0].name, "requirement")

    def test_dangerous_code_never_reaches_the_sandbox(self):
        evil = "import os\ndef total(a):\n    return os.getcwd()\n"
        r = self.builder(fake_llm(code=evil)).new("x")
        self.assertFalse(r.ready)
        self.assertTrue(any(s.name == "security scan" and not s.ok for s in r.stages))
        self.assertFalse(any(s.name == "sandbox build" for s in r.stages))
        self.assertFalse((self.ws / "modules" / "build" / "gst_calc" / "v1" / "module.py").exists())

    def test_failing_tests_are_repaired_with_the_error(self):
        wrong = GOOD_CODE.replace("rate / 100", "rate / 10")
        llm = fake_llm(codes=[(wrong, GOOD_TESTS), (GOOD_CODE, GOOD_TESTS)])
        r = self.builder(llm).new("x")
        self.assertTrue(r.ready, r.text())

    def test_it_gives_up_after_three_tries(self):
        wrong = GOOD_CODE.replace("rate / 100", "rate / 10")
        llm = fake_llm(codes=[(wrong, GOOD_TESTS)])
        r = self.builder(llm).new("x")
        self.assertFalse(r.ready)
        self.assertEqual(sum(1 for c in llm.calls if c.startswith("Write the module")), 3)

    def test_too_few_tests_do_not_count(self):
        one = "import unittest\nfrom module import total\nclass T(unittest.TestCase):\n    def test_a(self):\n        self.assertEqual(total(100), 118.0)\n"
        r = self.builder(fake_llm(tests=one)).new("x")
        self.assertFalse(r.ready)
        self.assertIn("at least", r.text())

    def test_endless_loop_is_stopped(self):
        loop = "def total(a):\n    while True:\n        pass\n"
        tests = "import unittest\nfrom module import total\nclass T(unittest.TestCase):\n    def test_a(self):\n        total(1)\n    def test_b(self):\n        total(1)\n    def test_c(self):\n        total(1)\n"
        b = vm.ModuleBuilder(self.ws, fake_llm(code=loop, tests=tests), runner=lambda f, mode, *e, timeout=2: vm.run_sandboxed(f, mode, *e, timeout=2))
        r = b.new("x")
        self.assertFalse(r.ready)
        self.assertIn("longer than", r.text())

    def test_slow_module_fails_the_performance_test(self):
        slow = "def total(a):\n    t = 0\n    for i in range(3000000):\n        t += i\n    return t\n"
        tests = "import unittest\nfrom module import total\nclass T(unittest.TestCase):\n    def test_a(self):\n        self.assertTrue(total(1) > 0)\n    def test_b(self):\n        self.assertTrue(total(1) > 0)\n    def test_c(self):\n        self.assertTrue(total(1) > 0)\n"
        r = self.builder(fake_llm(code=slow, tests=tests)).new("x")
        self.assertFalse(r.ready)
        self.assertTrue(any(s.name == "performance test" and not s.ok for s in r.stages))

    def test_the_sandbox_has_no_network(self):
        tests = "import unittest\nimport socket\nclass T(unittest.TestCase):\n    def test_a(self):\n        pass\n"
        folder = self.ws / "s"
        folder.mkdir()
        (folder / "module.py").write_text("x = 1\n")
        (folder / "test_module.py").write_text(tests)
        # the harness itself blocks connect: check through a module run of a function that tries (scan is skipped on purpose here)
        (folder / "module.py").write_text("import socket\ndef go():\n    try:\n        socket.create_connection(('example.com', 80), 1)\n        return 'connected'\n    except OSError as e:\n        return str(e)\n")
        ok, out, err = vm.run_sandboxed(folder, "run", "go", "{}")
        self.assertIn("switched off", out)

    def deployed(self, llm=None):
        b = self.builder(llm or fake_llm())
        self.assertTrue(b.new("x").ready)
        return b

    def test_deploy_run_and_rollback(self):
        b = self.deployed()
        self.assertIn("v1 is live", b.deploy("gst_calc"))
        self.assertEqual(b.run("gst_calc", "total", '{"amount": 1000}'), "1180.0")
        self.assertEqual(b.run("gst_calc", "average", "[[2, 4]]"), "3.0")
        self.assertIn("public", b.run("gst_calc", "_private", "{}"))
        self.assertIn("JSON", b.run("gst_calc", "total", "{bad"))
        # a second version, then back
        b.llm = fake_llm(code=GOOD_CODE.replace("18", "28"), tests=GOOD_TESTS.replace("1180.0", "1280.0"))
        self.assertTrue(b.new("x").ready)
        self.assertIn("v2 is live", b.deploy("gst_calc"))
        self.assertEqual(b.run("gst_calc", "total", '{"amount": 1000}'), "1280.0")
        self.assertEqual(b.rollback("gst_calc"), "Back to v1.")
        self.assertEqual(b.run("gst_calc", "total", '{"amount": 1000}'), "1180.0")
        self.assertIn("switched off", b.rollback("gst_calc"))
        self.assertIn("not live", b.run("gst_calc", "total", "{}"))

    def test_changed_files_are_refused(self):
        b = self.deployed()
        build = self.ws / "modules" / "build" / "gst_calc" / "v1" / "module.py"
        build.write_text(build.read_text() + "\n# changed\n")
        self.assertIn("changed after it was tested", b.deploy("gst_calc"))

    def test_live_file_tampering_is_caught_at_run_time(self):
        b = self.deployed()
        b.deploy("gst_calc")
        live = self.ws / "modules" / "live" / "gst_calc" / "module.py"
        live.write_text("import os\ndef total(amount):\n    return os.getcwd()\n")
        self.assertIn("not what you approved", b.run("gst_calc", "total", '{"amount": 1}'))

    def test_a_failed_check_on_the_live_copy_undoes_the_deploy(self):
        calls = []

        def runner(folder, mode, *extra, timeout=15):
            calls.append((str(folder), mode))
            if "live" in Path(folder).parts:
                return True, json.dumps({"ran": 3, "failed": 1, "ok": False}), ""
            return vm.run_sandboxed(folder, mode, *extra, timeout=timeout)
        b = vm.ModuleBuilder(self.ws, fake_llm(), runner=runner)
        self.assertTrue(b.new("x").ready)
        text = b.deploy("gst_calc")
        self.assertIn("undone", text)
        self.assertIn("switched off", text)
        self.assertIn("not live", b.list())
        self.assertIn("failed", b.describe("gst_calc"))

    def test_remove_and_unknown_names(self):
        b = self.deployed()
        b.deploy("gst_calc")
        self.assertIn("Removed", b.remove("gst_calc"))
        self.assertIn("No module", b.describe("gst_calc"))
        self.assertIn("No passed version", b.deploy("gst_calc"))
        self.assertIn("No modules yet", b.list())


class ControllerTest(unittest.TestCase):
    def make(self, gemini="key"):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        calls = []
        c = Controller(Config("1:abc", chat_id=42, gemini_key=gemini), Path(tmp.name), lambda kind, arg: calls.append((kind, arg)) or "done")
        return c, calls

    def test_new_needs_a_key_and_text(self):
        c, calls = self.make(gemini="")
        self.assertIn("gemini_key", c.handle(42, "/module new a tool")[0][1])
        c, calls = self.make()
        self.assertIn("Use /module new", c.handle(42, "/module new")[0][1])
        c.handle(42, "/module new gst calculator")
        self.assertEqual(calls, [("module_new", "gst calculator")])

    def test_deploy_and_remove_wait_for_confirm(self):
        c, calls = self.make()
        self.assertIn("/confirm", c.handle(42, "/module deploy gst_calc")[0][1])
        self.assertEqual(calls, [])
        c.handle(42, "/confirm")
        self.assertEqual(calls, [("module_deploy", "gst_calc")])
        c.handle(42, "/module remove gst_calc")
        c.handle(42, "/cancel")
        c.handle(42, "/confirm")
        self.assertEqual(len(calls), 1)

    def test_run_list_show_rollback_pass_through(self):
        c, calls = self.make()
        c.handle(42, '/module run gst_calc total {"amount": 5}')
        c.handle(42, "/module list")
        c.handle(42, "/module show gst_calc")
        c.handle(42, "/module rollback gst_calc")
        self.assertEqual(calls[0], ("module_run", json.dumps({"name": "gst_calc", "function": "total", "args": '{"amount": 5}'})))
        self.assertEqual([k for k, _ in calls[1:]], ["module_list", "module_show", "module_rollback"])
        self.assertIn("Use /module run", c.handle(42, "/module run gst_calc")[0][1])
        self.assertIn("Use /module new", c.handle(42, "/module banana")[0][1])

    def test_strangers_get_nothing(self):
        c, calls = self.make()
        self.assertEqual(c.handle(7, "/module new x"), [])


if __name__ == "__main__":
    unittest.main()
