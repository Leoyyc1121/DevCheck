"""Reproduce the approved first-answer score. No model access or generated test execution."""
import hashlib
import json
import re
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "fixtures/ai-evaluation"
EVIDENCE = ROOT / "evidence/M4/DEV-011"
REVIEWED = "a698368b0148c16234e2af5023e603e6abfff76c29314f82c1bb094b36d4e1b0"


def require(ok, why):
    if not ok:
        raise ValueError(why)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def checked(filename, expected):
    data = (DATA / filename).read_bytes()
    require(sha(data) == expected, filename)
    return json.loads(data)


def prepare(base):
    manifest = checked("manifest.json", "443025c77bc9393b91f882c14f4ba59e891d4f305fa5485992cc882a826fbf32")
    oracle = checked("expected.json", manifest["oracles"]["sha256"])
    ids = [item["id"] for item in manifest["cases"]]
    ids.extend(q for q in manifest["plan"]["repeatIds"] for _ in range(2))
    rows = [json.loads(file.read_bytes()) for file in sorted((EVIDENCE / "attempts").glob("*.json"))]
    require(len(rows) == len(ids) == 16, "incomplete experiment")
    require(sha("".join(row.get("answer","") for row in rows[:10]).encode()) == REVIEWED, "unreviewed answers")
    modules = []
    legal = 0
    budget = 0
    for i, (row, q) in enumerate(zip(rows, ids), 1):
        require(row["attempt"] == i and row["question"] == q and row["first"] == (i <= 10), "attempt order")
        require(row["model"] == "deepseek-flash" and row["templateHash"] == rows[0]["templateHash"], "drift")
        budget += 2 * row["inputTokens"] + 8 * row["outputTokens"]
        require(budget == row["cumulativeMicroCny"] <= 5000000, "usage")
        require(sha(row["answer"].encode()) == row["responseHash"], "changed response")
        answer = json.loads(row["answer"])
        ok = answer["sourceRefs"] == oracle[q]["requiredSourceRefs"]
        print(i, q, row["result"], "refs", ok, row["responseHash"][:12])
        if i > 10:
            continue
        legal += ok
        if row["result"] != "REVIEW_REQUIRED":
            continue
        source = checked(q + ".json", manifest["cases"][i-1]["input"]["sha256"])["sources"][0]
        path = answer["relativeTestPath"]
        require(re.fullmatch(r"src/test/java/eval/\w+Test\.java", path), "unreviewed destination")
        module = base / q
        for dest, text in [(source["path"], source["text"]), (path, answer["code"])]:
            out = module / dest
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(text.encode())
        template = (ROOT / "demo/pom.xml").read_text(encoding="utf-8")
        (module / "pom.xml").write_text(template.replace("price-demo", q), encoding="utf-8")
        modules.append(q)
    (base / "pom.xml").write_text(
        "<project><modelVersion>4.0.0</modelVersion><groupId>eval</groupId><artifactId>first</artifactId>"
        "<version>1</version><packaging>pom</packaging><modules>"
        + "".join(f"<module>{q}</module>" for q in modules) + "</modules></project>", encoding="utf-8")
    print("sources", legal, "/10; peak upper CNY", budget / 1000000, flush=True)
    return modules, legal


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as folder:
        base = Path(folder)
        modules, legal = prepare(base)
        # Only the temporary reactor is mounted. No model credential or host Maven settings.
        run = subprocess.run(["docker", "run", "--rm", "-v", str(base) + ":/eval", "-w", "/eval",
                              "maven:3.9.11-eclipse-temurin-21", "mvn", "-V", "-B", "-ntp", "-fae",
                              "-Dmaven.compiler.proc=none", "test-compile"], timeout=420)
        passed = [q for q in modules if list((base / q / "target/test-classes/eval").glob("*Test.class"))]
        print("Compiled first attempts", passed, len(passed), "/10")
        require(run.returncode == 0 and len(passed) >= 8 and legal == 10, "review individual compiler results")
