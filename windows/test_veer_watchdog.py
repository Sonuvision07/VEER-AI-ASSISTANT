import unittest

import veer_watchdog as w


class Clock:
    def __init__(self):
        self.t = 1000.0

    def __call__(self):
        return self.t


def make(enabled=True, url="http://127.0.0.1:11434", up=False):
    clock = Clock()
    state = {"up": up, "started": 0}

    def check(_u):
        return state["up"], 0.01, "" if state["up"] else "URLError"

    def start():
        state["started"] += 1
        return True

    return w.Watchdog(url, enabled, check, start, clock), clock, state


class WatchdogTests(unittest.TestCase):
    def test_nothing_happens_while_the_server_is_up(self):
        d, _c, s = make(up=True)
        self.assertEqual([d.tick() for _ in range(5)], [""] * 5)
        self.assertEqual(s["started"], 0)

    def test_restart_only_after_three_failures_in_a_row(self):
        d, _c, s = make()
        self.assertEqual(d.tick(), "")
        self.assertEqual(d.tick(), "")
        self.assertIn("started Ollama again", d.tick())
        self.assertEqual(s["started"], 1)

    def test_one_good_answer_resets_the_count(self):
        d, _c, s = make()
        d.tick(); d.tick()
        s["up"] = True
        d.tick()
        s["up"] = False
        d.tick(); d.tick()
        self.assertEqual(s["started"], 0)

    def test_waits_longer_each_time_and_stops_after_three_per_hour(self):
        d, c, s = make()
        for _ in range(3):
            d.tick()
        self.assertEqual(s["started"], 1)
        self.assertEqual(d.tick(), "")           # too soon: must wait 60 s
        c.t += 61
        d.tick()
        self.assertEqual(s["started"], 2)
        c.t += 100
        self.assertEqual(d.tick(), "")           # second wait is 120 s
        c.t += 30
        d.tick()
        self.assertEqual(s["started"], 3)
        c.t += 500
        self.assertIn("stopped", d.tick())       # the limit: 3 per hour
        self.assertEqual(s["started"], 3)
        c.t += 4000                              # an hour later it may try again
        d.tick()
        self.assertEqual(s["started"], 4)

    def test_a_remote_server_is_watched_never_restarted(self):
        d, _c, s = make(url="http://192.168.1.50:11434")
        msgs = [d.tick() for _ in range(4)]
        self.assertEqual(s["started"], 0)
        self.assertTrue(any("only watched" in m for m in msgs))

    def test_off_by_default_means_no_restart(self):
        d, _c, s = make(enabled=False)
        msgs = [d.tick() for _ in range(4)]
        self.assertEqual(s["started"], 0)
        self.assertTrue(any("Auto-restart is off" in m for m in msgs))

    def test_is_local(self):
        self.assertTrue(w.is_local("http://localhost:11434"))
        self.assertTrue(w.is_local("http://127.0.0.1:1"))
        self.assertFalse(w.is_local("http://10.0.0.2:11434"))
        self.assertFalse(w.is_local("https://my.server.example"))
        self.assertFalse(w.is_local("not a url"))

    def test_report_covers_server_disk_and_gpu(self):
        d, _c, _s = make(up=True)
        text = d.report(disk=lambda: 3.2, gpu=lambda: 90)
        self.assertIn("answering", text)
        self.assertIn("LOW", text)
        self.assertIn("HOT", text)
        self.assertIn("off", make(enabled=False)[0].report(disk=lambda: 50, gpu=lambda: None))


if __name__ == "__main__":
    unittest.main()
