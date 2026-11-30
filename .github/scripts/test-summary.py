"""Print a Markdown test summary from JUnit XML reports (Maven Surefire), for the GitHub Actions run page.

    python3 test-summary.py "<title>" <reports-dir> >> "$GITHUB_STEP_SUMMARY"
"""
import glob
import sys
import xml.etree.ElementTree as ET

title, folder = sys.argv[1], sys.argv[2]
files = sorted(glob.glob(f"{folder}/TEST-*.xml"))
if not files:
    print(f"### ⚠️ {title}: no test reports\n\nThe build stopped before the tests ran.\n")
    sys.exit()

tests = skipped = 0
seconds = 0.0
failed = []
for path in files:
    suite = ET.parse(path).getroot()
    tests += int(suite.get("tests", 0))
    skipped += int(suite.get("skipped", 0))
    seconds += float((suite.get("time") or "0").replace(",", ""))
    for case in suite.iter("testcase"):
        problem = case.find("failure")
        if problem is None:
            problem = case.find("error")
        if problem is not None:
            message = (problem.get("message") or problem.get("type") or "").strip()
            message = message.splitlines()[0][:200] if message else ""
            failed.append((case.get("classname", "").rsplit(".", 1)[-1], case.get("name", ""), message))

passed = tests - skipped - len(failed)
icon = "❌" if failed else "✅"
print(f"### {icon} {title}: {passed} passed, {len(failed)} failed, {skipped} skipped ({seconds:.0f} s)\n")
if failed:
    print("| Class | Test | Message |\n|---|---|---|")
    for cls, name, message in failed:
        cell = lambda s: s.replace("|", "\\|").replace("\n", " ")
        print(f"| {cell(cls)} | {cell(name)} | {cell(message)} |")
    print()
print("The full Allure report is under **Artifacts** at the bottom of this page.\n")
