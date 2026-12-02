# -*- coding: utf-8 -*-
"""Execute the *actual Java* carrier mapping/validation, not a Python shadow implementation."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "android/src/local/njmu/autologin/CarrierHelper.java"
JAVA_TEST = r"""
import local.njmu.autologin.CarrierHelper;
public class CarrierHelperCheck {
    static void eq(String actual, String expected) {
        if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    }
    static void valid(String user, boolean expected) {
        if (CarrierHelper.isValidUsernameInput(user) != expected)
            throw new AssertionError("validation mismatch: " + user);
    }
    public static void main(String[] a) {
        eq(CarrierHelper.formatUsername("demo-user", "cmcc"), "demo-user@cmcc");
        eq(CarrierHelper.formatUsername("demo-user", "telecom"), "demo-user@telecom");
        eq(CarrierHelper.formatUsername("demo-user", "unicom"), "demo-user@unicom");
        eq(CarrierHelper.formatUsername("demo-user", "campus"), "demo-user");
        eq(CarrierHelper.formatUsername("demo-user@telecom", "cmcc"), "demo-user@cmcc");
        eq(CarrierHelper.inferCarrier("demo-user@unicom", null), "unicom");
        eq(CarrierHelper.inferCarrier("demo-user", null), "cmcc");
        valid("demo-user", true);
        valid("demo-user@CMCC", true);
        valid("demo-user@telecom", true);
        valid("demo-user@unicom", true);
        valid("demo-user@unknown", false);
        valid("demo-user@cmcc@unicom", false);
        valid("demo-user@", false);
        valid("demo user", false);
        valid("", false);
        System.out.println("PASS: 16 real-Java carrier mapping and input validation assertions");
    }
}
"""
with TemporaryDirectory() as tmp:
    tmp_path = Path(tmp)
    test_file = tmp_path / "CarrierHelperCheck.java"
    test_file.write_text(JAVA_TEST, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(tmp_path), str(SOURCE), str(test_file)], check=True)
    subprocess.run(["java", "-cp", str(tmp_path), "CarrierHelperCheck"], check=True)
