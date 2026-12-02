"""Read-only ADB regression check for a disposable Android emulator.

Start the emulator with an open NJMU_WLAN access point and no saved campus
network. Enable the app, approve the Android suggestion prompt if present,
and press Home. This check never selects a network or grants an approval.
"""
import argparse
import re
import subprocess
import time


def check_background_join(serial, timeout):
    def shell(*args):
        return subprocess.check_output(
            ["adb", "-s", serial, "shell", *args], encoding="utf-8", errors="replace"
        )

    package = "local.njmu.autologin"
    if shell("getprop", "ro.kernel.qemu").strip() != "1":
        raise ValueError("This test requires a disposable emulator")
    if not re.search(r"\sNJMU_WLAN\s+\[ESS\]", shell("cmd", "wifi", "list-scan-results")):
        raise ValueError("The test access point NJMU_WLAN must be in range")
    if re.search(r"^\s*\d+\s+NJMU_WLAN\s", shell("cmd", "wifi", "list-networks"), re.M):
        raise ValueError("A saved campus network would mask this regression")
    reliable = "isForeground=true" in shell("dumpsys", "activity", "services", package)
    if not reliable and not re.search(r"JOB #.*local\.njmu\.autologin/\.AuthJobService",
                                      shell("dumpsys", "jobscheduler", package)):
        raise ValueError("Enable either background mode before running the test")
    if any(package in line for line in shell("dumpsys", "activity", "activities").splitlines()
           if "mResumedActivity" in line or "topResumedActivity=" in line):
        raise ValueError("Put the app in the background before running the test")

    suggestions = shell("dumpsys", "wifi").partition("WifiNetworkSuggestionsManager - Networks Begin")[2]
    suggestions = suggestions.partition("WifiNetworkSuggestionsManager - Networks End")[0]
    owner = re.search(r"^Package Name: local\.njmu\.autologin\s*$(.*?)(?=^Package Name:|\Z)",
                      suggestions, re.M | re.S)
    if not owner or not re.search(r'SSID="NJMU_WLAN".*?isAutoJoinEnabled=true', owner[1]):
        raise AssertionError("Android has no auto-join candidate for NJMU_WLAN from this app")
    if "Has user approved: true" not in owner[1]:
        raise ValueError("Approve the Android Wi-Fi suggestion before running the test")

    deadline = time.monotonic() + timeout
    while True:
        status = shell("cmd", "wifi", "status")
        if re.search(r'^Wifi is connected to "NJMU_WLAN"$', status, re.M):
            print("PASS: Android joined the unsaved campus test AP with the app in the background")
            return
        if time.monotonic() >= deadline:
            raise AssertionError("Android did not join the visible campus AP while the app was in the background")
        time.sleep(1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="ADB serial of the test emulator")
    parser.add_argument("--timeout", type=int, default=200, help="Seconds to allow for system selection")
    options = parser.parse_args()
    check_background_join(options.serial, options.timeout)
