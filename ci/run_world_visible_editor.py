#!/usr/bin/env python3
"""Hosted native panel check, with byte-identical previously verified server logic."""
from __future__ import annotations
import hashlib
import os
from pathlib import Path
import re
import signal
import zipfile
import run_dedicated_compatibility as lifecycle
from panel_evidence_reuse import NORMAL_RUN,validate_normal_evidence

ROOT=lifecycle.ROOT
COORD=lifecycle.COORD
SERVER=lifecycle.SERVER
LOGS=lifecycle.LOGS
require=lifecycle.require
read=lifecycle.read
write=lifecycle.write
PRIOR_RUN="46934111275"
PRIOR_COMMIT="2cb695a26c87964c28dae19100c18a8a69e5072b"
PRIOR_SHA="1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d"
NORMAL_DIR=ROOT/"normal-panel-evidence"
PRIOR_DIR=NORMAL_DIR/"prior-green"/(PRIOR_RUN+"-attempt-1")

def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()

def compare_archives(candidate,prior):
    require(digest(prior)==PRIOR_SHA,"Wrong previously verified beta.2 archive")
    changed=[];unchanged=[];server_classes=[]
    with zipfile.ZipFile(candidate) as current,zipfile.ZipFile(prior) as old:
        names={n for n in current.namelist() if not n.endswith("/")}
        require(names=={n for n in old.namelist() if not n.endswith("/")},"Production archive entry set changed")
        for name in sorted(names):
            before=old.read(name);after=current.read(name)
            if before==after:
                unchanged.append(name)
                if name.startswith("dev/anya/lootrecipe/") and name.endswith(".class") and "/client/" not in name:
                    server_classes.append({"path":name,"sha256":hashlib.sha256(after).hexdigest()})
                continue
            ui=bool(re.fullmatch(r"dev/anya/lootrecipe/client/ManagerScreen(?:\$[A-Za-z0-9_]+)?\.class",name))
            metadata=name in {"META-INF/MANIFEST.MF","META-INF/neoforge.mods.toml"}
            require(ui or metadata,"Unexpected changed production entry: "+name)
            if metadata:require(after==before.replace(b"0.1.0-beta.2",b"0.1.0-beta.3"),"Metadata change exceeds candidate version")
            changed.append({"path":name,"beforeSha256":hashlib.sha256(before).hexdigest(),"afterSha256":hashlib.sha256(after).hexdigest()})
    require(any(x["path"]=="dev/anya/lootrecipe/client/ManagerScreen.class" for x in changed),"UI candidate did not change")
    require(len(server_classes)>=20,"Incomplete unchanged server-class comparison")
    return {"sourceCommit":os.environ["GITHUB_SHA"],"runId":os.environ["GITHUB_RUN_ID"],
            "previousRunId":PRIOR_RUN,"previousCommit":PRIOR_COMMIT,"previousCandidateSha256":PRIOR_SHA,
            "candidateSha256":digest(candidate),"changedEntries":changed,"unchangedEntryCount":len(unchanged),
            "unchangedServerClasses":server_classes,"allNonUiEntriesIdenticalExceptVersionMetadata":True,
            "scope":"All server logic, networking, rules, mixins and runtime resources match green beta.2 bytes; prior full-archive results remain labelled beta.2"}

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard free GitHub-hosted execution only")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository/branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    prior=PRIOR_DIR;m=read(prior/"manifest.json")
    require(m["runId"]==PRIOR_RUN and m["sourceCommit"]==PRIOR_COMMIT and m["newRecoveryChecksPassed"] is True
            and not m["validationErrors"],"Expected complete previous recovery evidence")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1 and jars[0].name=="Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar","Wrong candidate archive")
    normal=validate_normal_evidence(NORMAL_DIR,jars[0])
    comparison=compare_archives(jars[0],prior/m["candidateJars"][0]["path"])
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"panel-archive-comparison.json",comparison)
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    os.environ["LRM_EXPECTED_SHA256"]=digest(jars[0])
    os.environ["LRM_PANEL_COMPACT_ONLY"]="true"
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=creative\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable original Loot Manager panel fixture\n")
    report=lifecycle.REPORT
    report.update({"scope":"New compact native editor and backup rollback; completed normal-size/ordinary-reload evidence reused for the identical candidate",
                   "candidateSha256":digest(jars[0]),"previousGreenRun":PRIOR_RUN,"previousPassingMatricesRerun":False,
                   "normalStagesRerun":False,"reusedNormalRun":NORMAL_RUN,"reusedNormalManifestSha256":normal["manifestSha256"],
                   "priorEvidenceScope":"Original beta.2 runs retained under their actual JAR identity; server bytes compared, not relabelled as beta.3 runs"})
    proc=stream=None
    try:
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer","panel",False)
        lifecycle.await_file(COORD/"server-ready-panel.json",proc,240)
        lifecycle.client("panel")
        require(read(COORD/"server-panel.json")["passed"] is True,"Dedicated native panel behavior did not finish")
        require(not (COORD/"panel-reloaded.json").exists(),"Already completed normal reload must not be repeated")
        lifecycle.stop_server(proc,stream,"panel");proc=stream=None
        report["passed"]=True
    except BaseException as failure:
        report["failure"]=str(failure);raise
    finally:
        if proc:
            try:lifecycle.stop_server(proc,stream,"panel")
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"panel-orchestration.json",report)
    print("Native compact panel and backup rollback passed; exact-JAR normal/reload evidence retained",flush=True)

if __name__=="__main__":main()
