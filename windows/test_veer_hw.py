import unittest

import veer_hw


class HardwareTests(unittest.TestCase):
    def test_table_matches_the_phone_app(self):
        self.assertEqual(veer_hw.recommend(24)[:2], ("qwen2.5:7b", "qwen2.5:32b"))
        self.assertEqual(veer_hw.recommend(12)[:2], ("qwen2.5:3b", "qwen2.5:14b"))  # RTX 3060 12 GB
        self.assertEqual(veer_hw.recommend(8)[:2], ("qwen2.5:1.5b", "qwen2.5:7b"))
        self.assertEqual(veer_hw.recommend(2)[:2], ("qwen2.5:0.5b", "qwen2.5:3b"))

    def test_parse_nvidia_smi(self):
        self.assertEqual(veer_hw.parse_nvidia_smi("NVIDIA GeForce RTX 3060, 12288\n"), [("NVIDIA GeForce RTX 3060", 12288)])
        self.assertEqual(veer_hw.parse_nvidia_smi("garbage\n\nname, notanumber"), [])

    def test_report_with_and_without_gpu(self):
        self.assertIn("qwen2.5:14b", veer_hw.report([("RTX 3060", 12288)], 8))
        self.assertIn("No NVIDIA GPU", veer_hw.report([], 8))

    def test_biggest_gpu_is_used(self):
        self.assertIn("24 GB", veer_hw.report([("small", 6144), ("big", 24576)], 8))


if __name__ == "__main__":
    unittest.main()
