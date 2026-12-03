#!/usr/bin/env python3
"""One native parent-reference edit on exact beta.3; all earlier cases are reused."""
from __future__ import annotations
import os
from pathlib import Path
import shutil
import signal
import time
import run_dedicated_compatibility as lifecycle
from run_native_chests import JAR_NAME,JAR_SHA,JAR_BYTES,digest

ROOT=lifecycle.ROOT;COORD=lifecycle.COORD;SERVER=lifecycle.SERVER;LOGS=lifecycle.LOGS
require=lifecycle.require;read=lifecycle.read;write=lifecycle.write
PHASE="nested-chests"
PRIOR=ROOT/"prior-restart-evidence"
PRIOR_RUN="47020436328"
PRIOR_COMMIT="648ede48f93589c714b96646eed7dd498cf2822c"
PRIOR_MANIFEST="9b71529b161d3ce553751802359537079b8e8825435405f80ecce7a723c79a7f"
LOWER=ROOT/"ci/fixtures/stack-precedence/lower"

def validate_prior(candidate):
    require(candidate.name==JAR_NAME and candidate.stat().st_size==JAR_BYTES and digest(candidate)==JAR_SHA,
            "Production candidate must be byte-identical to accepted beta.3")
    require(digest(PRIOR/"manifest.json")==PRIOR_MANIFEST,"Accepted restart manifest changed")
    m=read(PRIOR/"manifest.json")
    require(m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager" and m["runId"]==PRIOR_RUN
            and m["sourceCommit"]==PRIOR_COMMIT and m["newNormalChestRestartChecksPassed"] is True and not m["validationErrors"],"Wrong prior accepted result")
    require(m["candidateJars"][0]["sha256"]==JAR_SHA and m["candidateJars"][0]["bytes"]==JAR_BYTES,"Prior JAR differs")
    listed=set()
    for line in (PRIOR/"SHA256SUMS.txt").read_text().splitlines():
        sha,name=line.split("  ",1);rel=Path(name);p=PRIOR/rel
        require(not rel.is_absolute() and ".." not in rel.parts and name not in listed,"Invalid prior evidence path")
        require(rel.parts[0] in {"candidate-jar","results","logs","screenshots","inputs","prior-green","manifest.json","README.md"},"Unapproved evidence category")
        require(p.is_file() and not p.is_symlink() and not any(x.is_symlink() for x in p.parents) and digest(p)==sha,"Prior checksum differs")
        listed.add(name)
    require(len(listed)==391 and listed=={p.relative_to(PRIOR).as_posix() for p in PRIOR.rglob("*") if p.is_file() and p!=PRIOR/"SHA256SUMS.txt"},"Prior bundle has missing or unlisted files")
    return {"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"manifestSha256":PRIOR_MANIFEST,
            "sameProductionJar":True,"verifiedFiles":391,"scope":"Entire accepted restart/chest/crafting/panel bundle unchanged; earlier beta.2 checks retain original package and scope"}

def approved_inputs(prior=PRIOR):
    matches=[p for p in prior.rglob("manifest.json") if read(p).get("runId")=="46848893416"]
    require(len(matches)==1,"Missing original approved public stack evidence")
    m=read(matches[0]);require(m["newStackChecksPassed"] and m["sourceCommit"]=="412349165c67ffaf3ab8196a3120b419b8591ece","Wrong public stack origin")
    previous=matches[0].parent/"inputs/original-public-stack/lower"
    files={}
    for source in sorted(LOWER.rglob("*")):
        if not source.is_file():continue
        rel=source.relative_to(LOWER)
        require(not source.is_symlink() and source.suffix in {".json",".mcmeta"},"Unexpected fixture input")
        require((previous/rel).is_file() and source.read_bytes()==(previous/rel).read_bytes(),"Approved lower-pack bytes changed")
        files[rel.as_posix()]={"sha256":digest(source),"bytes":source.stat().st_size}
    require(len(files)==6 and set(files)=={p.relative_to(previous).as_posix() for p in previous.rglob("*") if p.is_file()},"Approved lower-pack file set changed")
    return {"sourceCommit":os.environ["GITHUB_SHA"],"runId":os.environ["GITHUB_RUN_ID"],
            "approvedSourceRun":"46848893416","approvedSourceCommit":m["sourceCommit"],"files":files,
            "scope":"Exact existing public lower pack only; no new recipe/loot resource, private input or upper/conditional stack transition"}

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard free GitHub-hosted execution only")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository/branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1,"Expected one unchanged production candidate")
    reused=validate_prior(jars[0]);inputs=approved_inputs()
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    write(COORD/"nested-inputs.json",inputs)
    for rel in inputs["files"]:
        target=SERVER/"hosted-compatibility-world/datapacks/lrm-stack-lower"/rel
        target.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(LOWER/rel,target)
    os.environ["LRM_EXPECTED_SHA256"]=JAR_SHA
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=survival\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable approved Loot Manager nested reference fixture\n")
    # Reuse the accepted disposable-client launch setting from run 47020436328.
    # Default early-window startup is outside this gameplay check.
    fml=ROOT/("run-compatibility-client-"+PHASE)/"config/fml.toml"
    require(not fml.exists(),"Never overwrite an existing client loader config")
    fml.parent.mkdir(parents=True,exist_ok=True);fml.write_text("earlyWindowControl = false\n")
    report=lifecycle.REPORT
    report.update({"scope":"One native disable of an existing parent loot-table reference, matched fresh chests and retained independent control",
                   "candidateSha256":JAR_SHA,"reusedAcceptedEvidence":reused,"previousPassingCasesRerun":False,
                   "restartChecksRepeated":False,"rollbackChecksRepeated":False,"recipeChecksRepeated":False,"compactScreenshotsRepeated":False,
                   "fixtureInventoryGrants":0,"matchedLootSeed":42,
                   "renderedClientLaunchWorkaround":{"setting":"earlyWindowControl","value":False,"reusedFromRun":PRIOR_RUN,
                   "preLaunchConfigSha256":digest(fml),"scope":"Disposable client only; default early-window startup is not tested"}})
    proc=stream=None
    try:
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer",PHASE,False)
        deadline=time.monotonic()+240
        while not (COORD/("server-ready-"+PHASE+".json")).exists():
            require(proc.poll() is None,"Server exited before readiness")
            status=COORD/("server-"+PHASE+".json")
            if status.is_file():require("failure" not in read(status),"Nested setup failed: "+str(read(status).get("failure")))
            require(time.monotonic()<deadline,"Nested server readiness timed out");time.sleep(1)
        lifecycle.client(PHASE)
        require(read(COORD/("server-"+PHASE+".json"))["passed"] is True,"Native nested-reference edit did not finish")
        lifecycle.stop_server(proc,stream,PHASE);proc=stream=None;report["passed"]=True
    except BaseException as failure:report["failure"]=str(failure);raise
    finally:
        if proc:
            try:lifecycle.stop_server(proc,stream,PHASE)
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"nested-chests-orchestration.json",report)
    print("Exact beta.3 native nested-reference edit and fresh chest/control check passed",flush=True)

if __name__=="__main__":main()
