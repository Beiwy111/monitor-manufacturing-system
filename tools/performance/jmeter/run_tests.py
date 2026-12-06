"""Run bounded local JMeter workloads, preserve samples and process metrics."""
import argparse
import csv
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import time
from datetime import datetime

import psutil

HERE = Path(__file__).resolve().parent
JMETER = Path(os.environ.get("JMETER_HOME", r"D:\soft\apache-jmeter-5.6.3"))
JAVA = Path(os.environ.get("JAVA_HOME", r"D:\JDK17")) / "bin/java.exe"


def listening_pid(port):
    for c in psutil.net_connections(kind="tcp"):
        if c.status == psutil.CONN_LISTEN and c.laddr.port == port:
            return c.pid
    return None


def run_stage(root, name, threads, duration, ramp, kind="http", loops=-1, expected_failure=False):
    out = root / name
    out.mkdir(parents=True, exist_ok=False)
    plan = HERE / f"computer-{kind}.jmx"
    args = [str(JAVA), "-Xms256m", "-Xmx768m", "-jar", str(JMETER / "bin/ApacheJMeter.jar"),
            "-n", "-t", str(plan), f"-Jthreads={threads}", f"-Jduration={duration}",
            f"-Jramp={ramp}", f"-Jloops={loops}", "-Jthink_ms=200",
            "-Jjmeter.save.saveservice.assertion_results_failure_message=true",
            "-Jjmeter.save.saveservice.response_data=false",
            "-Jjmeter.save.saveservice.samplerData=false",
            "-Jjmeter.reportgenerator.overall_granularity=1000",
            "-l", str(out / "samples.jtl"), "-j", str(out / "jmeter.log"),
            "-e", "-o", str(out / "dashboard")]
    if kind == "http":
        args += [f"-Jaccounts={HERE.as_posix()}/accounts.local.csv"]
    else:
        args += ["-q", str(HERE / "db.local.properties")]
    if expected_failure:
        args += ["-Jexpected_user=deliberately_wrong_identity"]
    pids = {"backend": listening_pid(8088), "mysql": listening_pid(3306),
            "redis": listening_pid(6379)}
    if not pids["backend"] or not pids["mysql"]:
        raise RuntimeError("Start local backend on 8088 and MySQL on 3306 before running.")
    meta = dict(name=name, protocol=kind, threads=threads, duration_seconds=duration,
                ramp_seconds=ramp, loops=loops, think_ms=200,
                expected_failure=expected_failure, started=datetime.now().astimezone().isoformat(),
                pids=pids, jmx_sha256=hashlib.sha256(plan.read_bytes()).hexdigest(),
                command=args, cpu_logical=psutil.cpu_count(), memory_bytes=psutil.virtual_memory().total)
    print(f"START {name}: {threads} virtual users, {duration}s, {kind}", flush=True)
    with (out / "console.log").open("w", encoding="utf-8") as log:
        proc = subprocess.Popen(args, cwd=HERE, stdout=log, stderr=subprocess.STDOUT)
        pids["jmeter"] = proc.pid
        monitored = {}
        for key, pid in pids.items():
            if pid:
                try:
                    monitored[key] = psutil.Process(pid)
                    monitored[key].cpu_percent()
                except psutil.Error:
                    pass
        psutil.cpu_percent()
        with (out / "resources.csv").open("w", newline="", encoding="utf-8") as f:
            fields = ["timestamp_ms", "system_cpu_pct", "available_memory_mb"]
            for key in pids:
                fields += [key+"_cpu_pct_machine", key+"_rss_mb"]
            writer = csv.DictWriter(f, fieldnames=fields)
            writer.writeheader()
            deadline = time.monotonic() + duration + 120
            while proc.poll() is None:
                row = dict(timestamp_ms=int(time.time()*1000),
                           system_cpu_pct=psutil.cpu_percent(),
                           available_memory_mb=round(psutil.virtual_memory().available/1048576, 1))
                for key, mp in monitored.items():
                    try:
                        row[key+"_cpu_pct_machine"] = round(mp.cpu_percent()/psutil.cpu_count(), 2)
                        row[key+"_rss_mb"] = round(mp.memory_info().rss/1048576, 1)
                    except psutil.Error:
                        pass
                writer.writerow(row)
                f.flush()
                if time.monotonic() > deadline:
                    proc.terminate()
                    raise RuntimeError(f"Stage timed out: {name}; partial evidence preserved")
                time.sleep(1)
        meta["exit_code"] = proc.returncode
    jtl = out / "samples.jtl"
    rows = list(csv.DictReader(jtl.open(encoding="utf-8-sig"))) if jtl.exists() else []
    errors = [r for r in rows if r["success"].lower() != "true"]
    meta.update(finished=datetime.now().astimezone().isoformat(), samples=len(rows), errors=len(errors))
    # Positive run must contain every sampler. A negative identity check must stop at step 02.
    labels = {r["label"] for r in rows}
    expected = {"01 Login", "02 User Info", "03 Equipment List", "04 Equipment Detail",
                "05 Equipment Health", "06 MES Dashboard"} if kind == "http" else {
                    "JDBC Equipment Count", "JDBC Equipment Lookup"}
    if expected_failure:
        passed = (len(errors) == 1 and errors[0]["label"] == "02 User Info"
                  and "Session identity mismatch" in errors[0].get("failureMessage", "")
                  and labels == {"01 Login", "02 User Info"})
    else:
        passed = bool(rows) and not errors and expected <= labels
    meta["validated"] = passed and proc.returncode == 0 and (out/"dashboard/index.html").exists()
    (out / "execution.json").write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"END {name}: {len(rows)} samples, {len(errors)} errors, validated={meta['validated']}", flush=True)
    if not meta["validated"]:
        print("Inspect samples.jtl failureMessage and jmeter.log; no higher load will be started.", flush=True)
        for r in errors[:3]:
            print({k:r.get(k) for k in ("label","responseCode","failureMessage")}, flush=True)
        raise RuntimeError(f"Validation failed: {name}")
    return meta


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--mode", choices=["smoke","suite","jdbc","gui","report"], default="smoke")
    ap.add_argument("--output", type=Path)
    opts = ap.parse_args()
    if opts.mode == "gui":
        subprocess.Popen([str(JAVA.with_name("javaw.exe")), "-Xms256m", "-Xmx768m",
                          "-jar", str(JMETER / "bin/ApacheJMeter.jar"), "-t",
                          str(HERE/"computer-http.jmx"),
                          f"-Jaccounts={HERE.as_posix()}/accounts.local.csv",
                          "-Jlanguage=zh_CN", "-Jthreads=1", "-Jloops=2",
                          "-j", str(HERE/"results/gui.log")], cwd=HERE)
        print("Opened JMeter GUI: 1 user, 2 loops for classroom demonstration.")
        return
    if opts.mode == "report":
        latest = HERE/"latest-result.local.properties"
        if not latest.exists():
            raise RuntimeError("Run a test first.")
        last = Path(latest.read_text(encoding="utf-8"))
        choices = [last.parent/"打开这里.html", last/"http-20/dashboard/index.html",
                   last/"functional-smoke/dashboard/index.html", last/"jdbc-05/dashboard/index.html"]
        report = next((p for p in choices if p.exists()), None)
        if report is None:
            raise RuntimeError(f"No dashboard exists under {last}")
        os.startfile(report)
        print(f"Opened: {report}")
        return
    root = opts.output or HERE / "results" / datetime.now().strftime("%Y%m%d-%H%M%S")
    root.mkdir(parents=True, exist_ok=True)
    stages = []
    if opts.mode == "smoke":
        stages.append(run_stage(root, "functional-smoke", 2, 30, 1, loops=3))
    elif opts.mode == "jdbc":
        stages.append(run_stage(root, "jdbc-05", 5, 30, 5, kind="jdbc"))
    else:
        stages.append(run_stage(root, "functional-smoke", 2, 30, 1, loops=3))
        stages.append(run_stage(root, "assertion-negative", 1, 15, 1, loops=1, expected_failure=True))
        stages.append(run_stage(root, "jdbc-smoke", 1, 15, 1, kind="jdbc", loops=1))
        stages.append(run_stage(root, "warmup", 3, 15, 3))
        for threads in (1, 5, 10, 20):
            stages.append(run_stage(root, f"http-{threads:02}", threads, 60, min(threads,10)))
            time.sleep(3)
        stages.append(run_stage(root, "jdbc-05", 5, 30, 5, kind="jdbc"))
    (root / "suite.json").write_text(json.dumps(stages, ensure_ascii=False, indent=2), encoding="utf-8")
    (HERE / "latest-result.local.properties").write_text(str(root.resolve()), encoding="utf-8")
    print(f"RESULTS: {root.resolve()}", flush=True)


if __name__ == "__main__":
    main()
