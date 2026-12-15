"""Exercise ONLY the explicitly named, disposable DevCheck Compose stack. Keep its volume."""
import argparse
import json
from pathlib import Path
import subprocess
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, build_opener, ProxyHandler
from uuid import uuid4

HERE = Path(__file__).resolve().parent
args = argparse.ArgumentParser()
args.add_argument("-p", "--project", required=True)
stack = args.parse_args().project
if not stack.startswith("devcheck-m4"):
    raise SystemExit("Use an isolated project name beginning with devcheck-m4")
client = build_opener(ProxyHandler({}))


def dc(*cmd):
    result = subprocess.check_output(["docker", "compose", "-p", stack, "-f", str(HERE / "compose.yaml"), *cmd])
    return result.decode().strip()


def check(test, why):
    if not test:
        raise RuntimeError(why)


def api(path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = Request(base + "/api/" + path, data=data, headers={"Content-Type": "application/json"})
    with client.open(req, timeout=10) as response:
        return json.load(response)


def wait_for(query, timeout=120):
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        try:
            value = query()
            if value:
                return value
        except (URLError, TimeoutError, ConnectionError):
            pass
        time.sleep(1)
    raise TimeoutError("Expected state not reached")


def read_back():
    wait_for(lambda: api("health/ready") == {"status": "UP", "mode": "REAL"})
    check(any(p["projectId"] == pid and p["name"] == name for p in api("projects")), "project lost")
    check(api(path + "/criteria/AC-PRICE-01") == criterion, "criterion changed")
    check(api("jobs/" + jid)["changeReport"] == report, "job report changed")
    check(report in api(path + "/change-reports"), "history changed")
    print("REAL UP project", pid, "ac", criterion["acId"], "report", report["reportId"], flush=True)


dc("config", "--quiet")
endpoint = dc("port", "app", "8080")
check(endpoint.startswith("127.0.0.1:"), "Expect loopback")
base = "http://" + endpoint
db = dc("ps", "-q", "db")
app = dc("ps", "-q", "app")
check(db and app, "Missing services")
ports = subprocess.check_output(["docker", "inspect", "-f", "{{json .HostConfig.PortBindings}}", db])
check(not json.loads(ports), "Database port published")
name = "Compose-" + uuid4().hex[:10]
print("target", base, "project", name)
pid = api("projects", {"name": name})["projectId"]
path = "projects/" + pid
api(path + "/criteria", {"acId": "AC-PRICE-01", "text": "Check original price", "expectedRevision": 0,
                          "selectedPaths": ["src/main/java/demo/Price.java"]})
criterion = api(path + "/criteria/AC-PRICE-01")
request = json.loads((HERE.parent / "fixtures/git/empty-change-job-request.json").read_text("utf-8"))
jid = api(path + "/change-jobs", request)["jobId"]
report = wait_for(lambda: api("jobs/" + jid).get("changeReport"), 35)
check(report["suggestionStatus"] == "NOT_REQUESTED", "Unexpected model access")
read_back()
dc("up", "-d", "--force-recreate", "--wait", "app")
check(app != dc("ps", "-q", "app"), "app was not replaced")
read_back()
dc("restart", "db")
read_back()
try:
    dc("stop", "db")
    try:
        api("health/ready")
    except HTTPError as e:
        check(e.code == 503 and json.load(e)["status"] == "DOWN", "Unexpected status")
        print("db stopped, readiness 503 DOWN")
    else:
        raise RuntimeError("False readiness")
finally:
    dc("up", "-d", "--wait", "db")
read_back()
check(dc("ps", "-q", "db") == db, "Wrong DB container")
print("PASS", name, pid)
