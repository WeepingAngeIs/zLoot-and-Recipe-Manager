#!/usr/bin/env python3
"""Hosted-only original fixture. Launches separate server and rendered-client JVMs."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import time

ROOT=Path(__file__).resolve().parents[1]
COORD=ROOT/"compat-coordination"
LOGS=ROOT/"compatibility-logs"
SERVER=ROOT/"run-dedicated-compatibility"
REPORT={"schemaVersion":1,"sourceCommit":os.environ.get("GITHUB_SHA"),"runId":os.environ.get("GITHUB_RUN_ID"),
        "scope":"Separate packaged dedicated server and native clients on a standard free GitHub-hosted Linux runner",
        "privateServerDataUsed":False,"processes":[],"passed":False}

def require(ok,message):
    if not ok: raise RuntimeError(message)

def read(path):
    return json.loads(path.read_text())

def write(path,data):
    temp=path.with_suffix(".tmp")
    temp.write_text(json.dumps(data,indent=2)+"\n")
    temp.replace(path)

def gate_prior(jar):
    prior=ROOT/"prior-green-evidence"
    m=read(prior/"manifest.json")
    require(m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager" and m["runId"]=="46837443554"
            and m["testedCommit"]=="6f9f7b319f015493acbce3a9316eacfe08e4ce24","Unexpected prior evidence")
    candidate=m["candidateJars"][0]
    digest=hashlib.sha256(jar.read_bytes()).hexdigest()
    require(candidate["allEvidenceChecksSuccessful"] is True and not m["evidenceValidationErrors"],"Prior batch was not green")
    require(candidate["sha256"]==digest and candidate["bytes"]==jar.stat().st_size,
            "Production JAR changed: obtain matching green regression evidence before reusing the previous batch")
    return digest

def launch(task,phase,rendered):
    env=os.environ.copy()
    env["LRM_COMPAT_PHASE"]=phase
    command=["gradle","--no-daemon","-Dorg.gradle.jvmargs=-Xmx512m","--max-workers=2",task]
    if rendered:command=["xvfb-run","-a","-s","-screen 0 1280x720x24",*command]
    log=LOGS/(("client-" if rendered else "server-")+phase+"-launch.log")
    stream=log.open("w")
    proc=subprocess.Popen(command,cwd=ROOT,env=env,stdin=subprocess.DEVNULL,stdout=stream,stderr=subprocess.STDOUT,start_new_session=True)
    REPORT["processes"].append({"task":task,"phase":phase,"launcherPid":proc.pid,"rendered":rendered})
    print("Started",task,phase,flush=True)
    return proc,stream

def await_file(path,proc,budget):
    deadline=time.monotonic()+budget
    while not path.exists():
        require(proc.poll() is None,"Process exited before producing "+path.name)
        require(time.monotonic()<deadline,"Timed out waiting for "+path.name)
        time.sleep(1)
    return read(path)

def await_exit(proc,budget):
    deadline=time.monotonic()+budget
    while proc.poll() is None:
        require(time.monotonic()<deadline,"Hosted process exceeded its bounded fixture budget")
        time.sleep(1)
    require(proc.returncode==0,"Hosted process exited with code "+str(proc.returncode))

def copy_logs(game,label):
    for name in ("latest.log","debug.log"):
        source=game/"logs"/name
        if source.is_file():shutil.copyfile(source,LOGS/(label+"-"+name))

def stop_server(proc,stream,phase):
    if proc and proc.poll() is None:
        write(COORD/("stop-server-"+phase+".json"),{"fixtureOnly":True,"operation":"normal server halt"})
        await_exit(proc,90)
    if stream:stream.close()
    copy_logs(SERVER,"server-"+phase)
    require(read(COORD/("server-stopped-"+phase+".json"))["normalServerStoppedEvent"] is True,
            "Server did not report normal shutdown")

def client(phase,bare=False):
    task="runDedicatedCompatibilityBareClient" if bare else "runDedicatedCompatibilityClient"
    proc,stream=launch(task,phase,True)
    try:
        await_exit(proc,660)
        report=read(COORD/("client-"+phase+".json"))
        require(report["passed"] is True and report["complete"] is True,"Client scenario did not pass")
    finally:
        if proc.poll() is None:
            import signal
            os.killpg(proc.pid,signal.SIGTERM)
            try:proc.wait(timeout=15)
            except subprocess.TimeoutExpired:os.killpg(proc.pid,signal.SIGKILL)
        stream.close()
        copy_logs(ROOT/("run-compatibility-client-"+phase),"client-"+phase)

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Only standard GitHub-hosted execution is allowed")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository or branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1,"Expected exactly one production JAR")
    os.environ["LRM_EXPECTED_SHA256"]=gate_prior(jars[0])
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=creative\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=2\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable hosted Loot Manager fixture\n")
    proc=stream=None
    phase="first"
    try:
        proc,stream=launch("runDedicatedCompatibilityServer",phase,False)
        await_file(COORD/"server-ready-first.json",proc,240)
        client("edit")
        require(read(COORD/"server-first.json")["passed"] is True,"First server phase failed")
        stop_server(proc,stream,phase);proc=stream=None
        phase="restart"
        proc,stream=launch("runDedicatedCompatibilityServer",phase,False)
        await_file(COORD/"server-ready-restart.json",proc,240)
        client("noaddon",True)
        client("restart")
        require(read(COORD/"server-restart.json")["passed"] is True,"Restart server phase failed")
        stop_server(proc,stream,phase);proc=stream=None
        first=read(COORD/"identity-server-first.json");second=read(COORD/"identity-server-restart.json")
        require(first["processSession"]!=second["processSession"],"A new server JVM was not established")
        a=read(COORD/"identity-addon-client-edit.json");b=read(COORD/"identity-addon-client-restart.json")
        require(a["processSession"]!=b["processSession"],"A fresh client JVM was not established")
        REPORT["serverProcessRestartVerified"]=True
        REPORT["clientProcessRestartVerified"]=True
        REPORT["passed"]=True
    except BaseException as failure:
        REPORT["failure"]=str(failure)
        raise
    finally:
        if proc:
            try:stop_server(proc,stream,phase)
            except Exception as cleanup:
                REPORT["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:
                    import signal
                    os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"orchestration.json",REPORT)
    print("Dedicated compatibility lifecycle passed",flush=True)

if __name__=="__main__":main()
