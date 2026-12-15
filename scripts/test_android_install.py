"""Exercise install safety without connecting a phone."""
import subprocess
import unittest
from unittest.mock import patch

import install_android as client


class DeviceChecks(unittest.TestCase):
    @patch("install_android.output")
    def test_authorized(self, output):
        output.side_effect = ["device", "33", ""]
        self.assertEqual(client.check_device("adb", "phone1", 24, False), ["adb", "-s", "phone1"])

    @patch("install_android.output")
    def test_refuse(self, output):
        for replies in (["unauthorized"], ["device", "25"],
                        ["device", "33", "package:com.neu.acceleration"]):
            output.side_effect = replies
            with self.assertRaises(ValueError):
                client.check_device("adb", "phone1", 26, False)

    @patch("install_android.output")
    def test_explicit_replace(self, output):
        output.side_effect = ["device", "33", "package:com.neu.acceleration"]
        client.check_device("adb", "phone1", 26, True)

    @patch("install_android.subprocess.run")
    @patch("install_android.output")
    def test_install(self, output, run):
        target = ["adb", "-s", "phone1"]
        output.side_effect = ["  -R: disallow replacement", "package:/data/app/base.apk"]
        client.install(target, "client.apk", False)
        run.assert_called_once_with([*target, "install", "-R", "client.apk"], check=True)
        output.side_effect = [""]
        with self.assertRaises(ValueError):
            client.install(target, "client.apk", True)
        run.assert_called_with([*target, "install", "-r", "client.apk"], check=True)

    def test_bad_arguments(self):
        for options in (["--host", "invalid"], ["--host", "203.0.113.10", "--device", "phone1"],
                        ["--host", "192.168.1.1", "--replace"]):
            result = subprocess.run([client.sys.executable, client.__file__, "mesh", *options],
                                    capture_output=True)
            self.assertNotEqual(result.returncode, 0)


if __name__ == "__main__":
    unittest.main()
