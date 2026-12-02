#!/usr/bin/env python3
"""Run the actual offline recovery timing policy without an Android device."""
import pathlib
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[1]
POLICY = ROOT / "android/src/local/njmu/autologin/WifiRecoveryWindow.java"
CHECK = """
package local.njmu.autologin;
public class WifiRecoveryCheck {
    static void eq(long expected, long actual) {
        if (expected != actual) throw new AssertionError(expected + " != " + actual);
    }
    public static void main(String[] args) {
        long start = 10_000_000L;
        long grace = WifiRecoveryWindow.WAIT_MS;
        long cooldown = WifiRecoveryWindow.COOLDOWN_MS;
        eq(grace, WifiRecoveryWindow.remaining(start, start, 0));
        eq(1, WifiRecoveryWindow.remaining(start + grace - 1, start, 0));
        eq(0, WifiRecoveryWindow.remaining(start + grace, start, 0));
        long attempted = start + grace;
        eq(-1, WifiRecoveryWindow.remaining(attempted + 1, start, attempted));
        eq(-1, WifiRecoveryWindow.remaining(attempted + cooldown * 3, start, attempted));
        long nextLoss = attempted + 1000;
        eq(cooldown - 1000, WifiRecoveryWindow.remaining(nextLoss, nextLoss, attempted));
        eq(0, WifiRecoveryWindow.remaining(attempted + cooldown, nextLoss, attempted));
        eq(grace, WifiRecoveryWindow.remaining(start, start, start + 1000));
        System.out.println("PASS: 8 offline recovery window assertions");
    }
}
"""
with tempfile.TemporaryDirectory() as temp:
    test = pathlib.Path(temp) / "WifiRecoveryCheck.java"
    test.write_text(CHECK, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", temp, str(POLICY), str(test)], check=True)
    subprocess.run(["java", "-cp", temp, "local.njmu.autologin.WifiRecoveryCheck"], check=True)
