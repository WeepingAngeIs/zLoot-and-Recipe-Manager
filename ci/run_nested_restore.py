#!/usr/bin/env python3
"""Restore only the already-proven synthetic nested disable; reuse its native baseline."""
from __future__ import annotations
import os
from pathlib import Path
import shutil
import signal
import time
import run_dedicated_compatibility as lifecycle
from run_native_chests import JAR_NAME,JAR_SHA,JAR_BYTES,digest
from run_nested_chests import LOWER,approved_inputs as approved_lower_inputs

ROOT=lifecycle.ROOT;COORD=lifecycle.COORD;SERVER=lifecycle.SERVER;LOGS=lifecycle.LOGS
require=lifecycle.require;read=lifecycle.read;write=lifecycle.write
PHASE="nested-restore"
PRIOR=ROOT/"prior-nested-evidence"
PRIOR_RUN="47031865430"
PRIOR_COMMIT="d664cb3e90312192f8a5ad1138e010611329b7bc"
PRIOR_MANIFEST="98ea7ec73dc1cfe910525a9556e0d4954eadc7f1eb2f680cec8e606708483f0d"
TARGET="loot_recipe_manager_compat:stack_nested"

def validate_prior(candidate):
    require(candidate.name==JAR_NAME and candidate.stat().st_size==JAR_BYTES and digest(candidate)==JAR_SHA,
            "Production candidate must be byte-identical to accepted beta.3")
    require(digest(PRIOR/"manifest.json")==PRIOR_MANIFEST,"Accepted nested manifest changed")
    m=read(PRIOR/"manifest.json")
    require(m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager" and m["runId"]==PRIOR_RUN
            and m["sourceCommit"]==PRIOR_COMMIT and m["newNativeNestedChecksPassed"] is True and not m["validationErrors"],"Wrong prior accepted result")
    require(m["candidateJars"][0]["sha256"]==JAR_SHA and m["candidateJars"][0]["bytes"]==JAR_BYTES,"Prior JAR differs")
    listed=set()
    for line in (PRIOR/"SHA256SUMS.txt").read_text().splitlines():
        sha,name=line.split("  ",1);rel=Path(name);p=PRIOR/rel
        require(not rel.is_absolute() and ".." not in rel.parts and name not in listed,"Invalid prior evidence path")
        require(rel.parts[0] in {"candidate-jar","results","logs","screenshots","inputs","prior-green","manifest.json","README.md"},"Unapproved evidence category")
        require(p.is_file() and not p.is_symlink() and not any(x.is_symlink() for x in p.parents) and digest(p)==sha,"Prior checksum differs")
        listed.add(name)
    require(len(listed)==428 and listed=={p.relative_to(PRIOR).as_posix() for p in PRIOR.rglob("*") if p.is_file() and p!=PRIOR/"SHA256SUMS.txt"},"Prior bundle has missing or unlisted files")
    return {"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"manifestSha256":PRIOR_MANIFEST,
            "sameProductionJar":True,"verifiedFiles":428,"scope":"Entire accepted native nested-disable/baseline bundle unchanged, including earlier evidence with its actual package and scope"}

def approved_inputs():return approved_lower_inputs(PRIOR)

def approved_reference():
    d=read(PRIOR/"results/nested-chests/server-nested-chests.json")
    require(d["passed"] and d["complete"] and d["runId"]==PRIOR_RUN and d["sourceCommit"]==PRIOR_COMMIT,"Prior native server evidence differs")
    states={x["stage"]:x["state"] for x in d["states"]}
    baseline=states["baseline-selected"];control=states["baseline-control"];disabled=states["disabled-selected"]
    rules=disabled["nestedSourceState"]["rules"]
    require(rules==[{"domain":"loot_table","source":TARGET,"path":"pools/0/entries/0","action":"disable","weight":0,
                    "baselineHash":"877daa7f62f2e22fff80371fb950f125fde248a44c33d01f4545af5ef696acd5"}],"Only the approved prior synthetic rule may be recreated")
    require(baseline["counts"]=={"minecraft:diamond":3,"minecraft:emerald":0}
            and disabled["counts"]=={"minecraft:diamond":0,"minecraft:emerald":0}
            and control["counts"]=={"minecraft:diamond":1,"minecraft:emerald":0},"Unexpected reused native baseline")
    return {"sourceCommit":os.environ["GITHUB_SHA"],"runId":os.environ["GITHUB_RUN_ID"],
            "priorRunId":PRIOR_RUN,"priorSourceCommit":PRIOR_COMMIT,"priorManifestSha256":PRIOR_MANIFEST,"candidateSha256":JAR_SHA,
            "scope":"Only the previously observed synthetic rule is recreated before first launch; no old save/player data is imported and no disable or persistence case is repeated",
            "initialRules":{"schemaVersion":1,"rules":rules},"baselineSelected":baseline,"baselineControl":control,"disabledSelected":disabled}

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard free GitHub-hosted execution only")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository/branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1,"Expected one unchanged production candidate")
    reused=validate_prior(jars[0]);inputs=approved_inputs();reference=approved_reference()
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    write(COORD/"nested-inputs.json",inputs);write(COORD/"nested-restore-reference.json",reference)
    for rel in inputs["files"]:
        target=SERVER/"hosted-compatibility-world/datapacks/lrm-stack-lower"/rel
        target.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(LOWER/rel,target)
    rules=SERVER/"config/loot_recipe_manager/rules.json"
    rules.parent.mkdir(parents=True);write(rules,reference["initialRules"])
    os.environ["LRM_EXPECTED_SHA256"]=JAR_SHA
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=survival\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable approved Loot Manager nested restore fixture\n")
    fml=ROOT/("run-compatibility-client-"+PHASE)/"config/fml.toml"
    require(not fml.exists(),"Never overwrite an existing client loader config")
    fml.parent.mkdir(parents=True,exist_ok=True);fml.write_text("earlyWindowControl = false\n")
    report=lifecycle.REPORT
    report.update({"scope":"One native Restore original and Apply of the existing approved parent override, followed by two matching fresh chest/control opens",
                   "candidateSha256":JAR_SHA,"reusedAcceptedEvidence":reused,"previousPassingCasesRerun":False,
                   "restartChecksRepeated":False,"disableMatrixRepeated":False,"recipeChecksRepeated":False,"compactScreenshotsRepeated":False,
                   "backupRollbackChecksRepeated":False,"fixtureInventoryGrants":0,"matchedLootSeed":42,
                   "syntheticRuleRecreatedBeforeFirstLaunch":True,"initialRulesSha256":digest(rules),
                   "referenceSha256":digest(COORD/"nested-restore-reference.json"),
                   "renderedClientLaunchWorkaround":{"setting":"earlyWindowControl","value":False,"reusedFromRun":PRIOR_RUN,
                   "preLaunchConfigSha256":digest(fml),"scope":"Disposable client only; default early-window startup is not tested"}})
    proc=stream=None
    try:
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer",PHASE,False)
        deadline=time.monotonic()+240
        while not (COORD/("server-ready-"+PHASE+".json")).exists():
            require(proc.poll() is None,"Server exited before readiness")
            status=COORD/("server-"+PHASE+".json")
            if status.is_file():require("failure" not in read(status),"Restore setup failed: "+str(read(status).get("failure")))
            require(time.monotonic()<deadline,"Restore server readiness timed out");time.sleep(1)
        lifecycle.client(PHASE)
        require(read(COORD/("server-"+PHASE+".json"))["passed"] is True,"Native nested restoration did not finish")
        lifecycle.stop_server(proc,stream,PHASE);proc=stream=None;report["passed"]=True
    except BaseException as failure:report["failure"]=str(failure);raise
    finally:
        if proc:
            try:lifecycle.stop_server(proc,stream,PHASE)
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"nested-restore-orchestration.json",report)
    print("Exact beta.3 native nested restoration matches reused baseline and unchanged control",flush=True)

if __name__=="__main__":main()
