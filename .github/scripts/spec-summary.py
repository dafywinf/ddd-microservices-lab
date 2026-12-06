"""Print a Markdown summary of a service's acceptance-spec runs (ATDD T11), for the GitHub Actions run page.

    python3 spec-summary.py "<service>" <spec-version> <gating-reports-dir> <pending-reports-dir> >> "$GITHUB_STEP_SUMMARY"

Gating: the component specs that aren't @Pending; any failure fails the build. Pending: the @Pending specs, run for
information only. Each is listed as passing (the service now has the behaviour: the spec repo can un-pend it after a
release) or failing (not built yet). Specs another service's tier skipped aren't listed. The first line is a headline.
"""
import glob
import sys
import xml.etree.ElementTree as ET

service, version, gating_dir, pending_dir = sys.argv[1:5]


def cases(folder):
    """(spec, outcome, message) for every test case in a Surefire reports folder; outcome is passed, failed or skipped."""
    found = []
    for path in sorted(glob.glob(f"{folder}/TEST-*.xml")):
        for case in ET.parse(path).getroot().iter("testcase"):
            name = f"{case.get('classname', '').rsplit('.', 1)[-1]}.{case.get('name', '')}"
            problem = case.find("failure")
            if problem is None:
                problem = case.find("error")
            if problem is not None:
                message = (problem.get("message") or problem.get("type") or "").strip()
                found.append((name, "failed", message.splitlines()[0][:200] if message else ""))
            elif case.find("skipped") is not None:
                found.append((name, "skipped", ""))
            else:
                found.append((name, "passed", ""))
    return found


def cell(text):
    return text.replace("|", "\\|").replace("\n", " ")


gating, pending = cases(gating_dir), cases(pending_dir)
gate_failed = [c for c in gating if c[1] == "failed"]
gate_passed = sum(1 for c in gating if c[1] == "passed")
now_pass = [c for c in pending if c[1] == "passed"]
still_fail = [c for c in pending if c[1] == "failed"]

if not gating:
    print(f"### ⚠️ {service} component specs ({version}): no gating results\n\nThe spec run stopped before any spec ran.\n")
else:
    icon = "❌" if gate_failed else "✅"
    print(f"### {icon} {service} component specs ({version}): {gate_passed} passed, {len(gate_failed)} failed "
          f"(gating); {len(now_pass)} of {len(now_pass) + len(still_fail)} pending specs pass\n")

print("#### Gating specs\n")
if gate_failed:
    print("| Spec | Message |\n|---|---|")
    for name, _, message in gate_failed:
        print(f"| {cell(name)} | {cell(message)} |")
    print()
else:
    print(f"All {gate_passed} passed.\n")

print("#### Pending specs (information only, never fail the build)\n")
if not now_pass and not still_fail:
    print("None ran for this service.\n")
else:
    print(f"**Now passing ({len(now_pass)})**: the service has the behaviour; the spec repo un-pends these after a release.\n")
    print("\n".join(f"- `{name}`" for name, _, _ in now_pass) or "- none")
    print(f"\n**Still failing ({len(still_fail)})**: behaviour not built yet.\n")
    print("\n".join(f"- `{name}`: {cell(message)}" for name, _, message in still_fail) or "- none")
    print()
