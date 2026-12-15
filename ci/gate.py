"""Run after a clean reactor verify. Only selected counters and test IDs leave the runner."""
import json
import re
import shutil
import tempfile
import xml.etree.ElementTree as ET
from pathlib import Path

SUITES = {
    "contracts": dict(BoundaryChangeTest=2, ChangeContract03Test=8, ContentHashesTest=1, ContractSmokeTest=3),
    "core": dict(EvidenceEngineTest=23, SurefireParserTest=11),
    "ai": dict(ChangeAdviceTest=11, ModelTasksTest=9, ProviderBoundaryTest=3),
    "local": dict(GitFactsTest=9, WorkspaceTest=8, TestCatalogTest=3),
    "server": dict(BoundedJobAndAtomicRollbackTest=8, ChangeSourceBindingTest=2,
                   OpenApiAndDtoValidationTest=5, RunEvidenceFlowTest=12, VersionedStorageAndRestContractTest=4),
    "it": dict(DevCheckLauncherTest=6, DevCheckRuntimeHarnessTest=1, WildFlyConfigPatcherTest=2,
               EvaluationManifestTest=1, OpenApiContractValidatorTest=2,
               ChangeFlowIT=1, DevCheckPlatformIT=8, DraftFlowIT=1, EvidenceFlowIT=3),
    "desktop": dict(ApiTest=6, ChangeReportTest=10, ModelProbeTest=7, WorkbenchIT=6, RealWorkbenchIT=1),
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def verify(root):
    results = {}
    branches = {}
    for module, required in SUITES.items():
        target = root / ("devcheck-" + module) / "target"
        for kind in ("surefire", "failsafe"):
            for path in sorted((target / (kind + "-reports")).glob("TEST-*.xml")):
                suite = ET.parse(path).getroot()
                name = suite.attrib["name"].split(".")[-1]
                key = f"{module}/{kind}/{name}"
                tests = suite.findall("testcase")
                require(key not in results and len(tests) == int(suite.attrib["tests"]) > 0, key + " count")
                for failure in ("skipped", "errors", "failures"):
                    require(int(suite.attrib[failure]) == 0, key + " " + failure)
                require(not suite.findall(".//skipped") and not suite.findall(".//failure")
                        and not suite.findall(".//error"), key + " unsuccessful")
                require(re.fullmatch(r"\w+", name), "invalid class name")
                # Suppress parameters, paths, streams, JVM properties and environment.
                results[key] = [re.match(r"\w*", t.attrib["name"])[0] for t in tests]
        for name, floor in required.items():
            kind = "failsafe" if name.endswith("IT") else "surefire"
            key = f"{module}/{kind}/{name}"
            require(len(results.get(key, [])) >= floor, key + " missing or reduced")
        if module in ("ai", "core"):
            report = ET.parse(target / "site/jacoco/jacoco.xml").getroot()
            require(report.get("name") == "devcheck-" + module, "wrong coverage report")
            b = report.find("counter[@type='BRANCH']")
            require(b is not None, "missing BRANCH")
            hit, miss = int(b.attrib["covered"]), int(b.attrib["missed"])
            require(miss >= 0 and hit > 0 and hit * 5 >= (hit + miss) * 4, module + " BRANCH < 80%")
            branches[module] = dict(covered=hit, missed=miss, percent=round(100 * hit / (hit + miss), 2))
    return dict(tests=sum(map(len, results.values())), skipped=0, errors=0, failures=0,
                branches=branches, suites=results)


def probe():
    # Mutate copies, never touch evidence or production test inputs.
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        for pattern in ("*-reports/TEST-*.xml", "site/jacoco/jacoco.xml"):
            for path in Path().glob("devcheck-*/target/" + pattern):
                (root / path.parent).mkdir(parents=True, exist_ok=True)
                shutil.copyfile(path, root / path)
        verify(root)
        suite = next(root.glob("devcheck-desktop/target/failsafe-reports/TEST-*.RealWorkbenchIT.xml"))
        saved = suite.read_bytes()
        suite.unlink()
        reject(root, "missing suite")
        for attr, value in (("tests", "0"), ("skipped", "1")):
            doc = ET.fromstring(saved)
            doc.set(attr, value)
            ET.ElementTree(doc).write(suite)
            reject(root, attr + "=" + value)
        suite.write_bytes(saved)
        for module in ("ai", "core"):
            xml = root / f"devcheck-{module}/target/site/jacoco/jacoco.xml"
            original = xml.read_bytes()
            xml.unlink()
            reject(root, module + " missing XML")
            doc = ET.fromstring(original)
            doc.find("counter[@type='BRANCH']").attrib.update(covered="79", missed="21")
            ET.ElementTree(doc).write(xml)
            reject(root, module + " 79%")
            xml.write_bytes(original)


def reject(root, case):
    try:
        verify(root)
    except (FileNotFoundError, ValueError):
        print("Rejected:", case)
        return
    raise RuntimeError("Gate falsely accepted " + case)


if __name__ == "__main__":
    result = verify(Path("."))
    probe()
    dest = Path("target/quality")
    dest.mkdir(parents=True, exist_ok=True)
    (dest / "reports.json").write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(result["tests"], "passed, no skips", result["branches"])
