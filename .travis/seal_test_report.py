#!/usr/bin/env python3
"""Print a surefire summary plus every skipped test with its reason.

Surefire 2.10 only prints a skip count; this lists each skipped test and the
@Ignore / Assume reason found in its source, as the last output of the run.
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

REPORTS = "target/surefire-reports"
TEST_SRC = "src/test/java"


def source_for(classname):
    path = os.path.join(TEST_SRC, classname.replace(".", "/") + ".java")
    if os.path.isfile(path):
        with open(path) as f:
            return f.read()
    return ""


def reason_for(classname, method, message):
    if message:
        return message
    src = source_for(classname)
    m = re.search(r"@Ignore(?:\(\s*\"([^\"]*)\"\s*\))?\s*(?:\n\s*@[^\n]*)*\s*public\s+(?:final\s+)?class", src)
    if m:
        return "class-level @Ignore in upstream source" + (": " + m.group(1) if m.group(1) else " (no message given upstream)")
    m = re.search(r"@Ignore(?:\(\s*\"([^\"]*)\"\s*\))?[^{;]*?void\s+" + re.escape(method) + r"\s*\(", src, re.S)
    if m:
        return "method-level @Ignore in upstream source" + (": " + m.group(1) if m.group(1) else " (no message given upstream)")
    m = re.search(r"(Assume\.assume\w+\([^;]*\));", src)
    if m:
        return "JUnit assumption not met: " + " ".join(m.group(1).split())
    return "skipped by JUnit (no reason recorded)"


def main():
    files = sorted(glob.glob(os.path.join(REPORTS, "TEST-*.xml")))
    if not files:
        print("SEAL-TEST-REPORT: no surefire reports found")
        return 1
    total = fail = err = skip = 0
    skipped = []
    for path in files:
        root = ET.parse(path).getroot()
        for tc in root.iter("testcase"):
            total += 1
            cls = tc.get("classname") or root.get("name")
            name = tc.get("name")
            if tc.find("failure") is not None:
                fail += 1
            elif tc.find("error") is not None:
                err += 1
            else:
                s = tc.find("skipped")
                if s is not None:
                    skip += 1
                    skipped.append((cls, name, reason_for(cls, name, s.get("message"))))
    print("")
    print("==================== SEAL TEST REPORT ====================")
    print("Test classes reported: %d" % len(files))
    print("Tests run: %d, Passed: %d, Failures: %d, Errors: %d, Skipped: %d"
          % (total, total - fail - err - skip, fail, err, skip))
    for cls, name, reason in skipped:
        print("SKIPPED %s.%s -- %s" % (cls, name, reason))
    print("==========================================================")
    return 0 if fail == 0 and err == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
