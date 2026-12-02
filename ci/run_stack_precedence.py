#!/usr/bin/env python3
"""New hosted-only pack-stack comparison; no repeat of beta.2 lifecycle cases."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil
import signal
import time
import run_dedicated_compatibility as lifecycle

ROOT=lifecycle.ROOT
COORD=lifecycle.COORD
SERVER=lifecycle.SERVER
LOGS=lifecycle.LOGS
require=lifecycle.require
read=lifecycle.read
write=lifecycle.write
PRIOR_RUN="46838468944"
PRIOR_COMMIT="227747bd619d34ff5c3b800259d6daa61820bac8"
EXPECTED_SHA="1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d"
STAGES=["upper-wins","unchanged-reload","lower-wins","conditional-top","restored-upper"]

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted",
            "Only standard free GitHub-hosted execution is allowed")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository or branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    prior=read(ROOT/"prior-green-evidence/manifest.json")
    require(prior["runId"]==PRIOR_RUN and prior["sourceCommit"]==PRIOR_COMMIT
            and prior["newDedicatedChecksPassed"] is True and not prior["validationErrors"],"Wrong or incomplete previous green evidence")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1,"Expected exactly one production candidate")
    digest=hashlib.sha256(jars[0].read_bytes()).hexdigest()
    require(digest==EXPECTED_SHA==prior["candidateJars"][0]["sha256"]
            and jars[0].stat().st_size==99765==prior["candidateJars"][0]["bytes"],
            "Production bytes changed; this narrow fixture cannot replace the matching regression evidence")
    os.environ["LRM_EXPECTED_SHA256"]=digest
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    packs={}
    source=ROOT/"ci/fixtures/stack-precedence"
    world=SERVER/"hosted-compatibility-world"
    for layer in ("lower","upper","conditional"):
        packs[layer]={}
        for item in sorted((source/layer).rglob("*")):
            if not item.is_file():continue
            require(not item.is_symlink() and item.suffix in (".json",".mcmeta"),"Unexpected fixture input")
            rel=item.relative_to(source/layer)
            target=world/"datapacks"/("lrm-stack-"+layer)/rel
            target.parent.mkdir(parents=True,exist_ok=True)
            shutil.copyfile(item,target)
            packs[layer][rel.as_posix()]={"sha256":hashlib.sha256(item.read_bytes()).hexdigest(),"bytes":item.stat().st_size}
    require(sum(len(files) for files in packs.values())==14,"Unexpected original input file set")
    write(COORD/"stack-inputs.json",{"sourceCommit":os.environ["GITHUB_SHA"],"runId":os.environ["GITHUB_RUN_ID"],
          "scope":"Original public fixture layers using vanilla items, derived from this repository's original compatibility examples",
          "privateInputsUsed":False,"fullUnyieldingStack":False,"packs":packs,"stages":STAGES})
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=creative\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable public Loot Manager stack fixture\n")
    report=lifecycle.REPORT
    report["scope"]="Five new public effective-stack comparisons, separate packaged server/client; existing beta.2 cases reused only"
    report["candidateSha256"]=digest
    report["previousGreenRun"]=PRIOR_RUN
    report["previousChecksRerun"]=False
    proc=stream=None
    try:
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer","stack",False)
        deadline=time.monotonic()+240
        while not (COORD/"server-ready-stack.json").exists():
            require(proc.poll() is None,"Server exited before readiness")
            if (COORD/"server-stack.json").is_file():
                status=read(COORD/"server-stack.json")
                require("failure" not in status,"Initial stack comparison failed: "+str(status.get("failure")))
            require(time.monotonic()<deadline,"Server did not complete initial stack selection")
            time.sleep(1)
        lifecycle.client("stack")
        server=read(COORD/"server-stack.json")
        require(server["passed"] is True and server["complete"] is True,"Stack comparison server did not pass")
        require([s["stage"] for s in server["states"]]==STAGES,"Missing effective-stack comparisons")
        lifecycle.stop_server(proc,stream,"stack");proc=stream=None
        report["passed"]=True
    except BaseException as failure:
        report["failure"]=str(failure)
        raise
    finally:
        if proc:
            try:lifecycle.stop_server(proc,stream,"stack")
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"stack-orchestration.json",report)
    print("Public effective-stack and precedence comparisons passed",flush=True)

if __name__=="__main__":main()
