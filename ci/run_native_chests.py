#!/usr/bin/env python3
"""One uncovered native fresh-chest path on the unchanged, already verified beta.3 JAR."""
from __future__ import annotations
import hashlib
import os
from pathlib import Path
import signal
import run_dedicated_compatibility as lifecycle

ROOT=lifecycle.ROOT
COORD=lifecycle.COORD
SERVER=lifecycle.SERVER
LOGS=lifecycle.LOGS
require=lifecycle.require
read=lifecycle.read
write=lifecycle.write
PRIOR=ROOT/"prior-crafting-evidence"
PRIOR_RUN="46991214012"
PRIOR_COMMIT="94a8be97bdcc0c66df97c7ea484b500ec2a8b7c2"
PRIOR_MANIFEST="76f6f303b72c97b4ca9235b488b382158b154e857eeb4fc04df6b6c02449ec1b"
JAR_NAME="Loot-and-Recipe-Manager-1.21.1-neoforge-0.1.0-beta.3.jar"
JAR_SHA="c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba"
JAR_BYTES=100002

def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()

def validate_prior(candidate):
    require(candidate.name==JAR_NAME and candidate.stat().st_size==JAR_BYTES and digest(candidate)==JAR_SHA,
            "Production candidate must be byte-identical to the accepted beta.3")
    require(digest(PRIOR/"manifest.json")==PRIOR_MANIFEST,"Accepted evidence manifest changed")
    m=read(PRIOR/"manifest.json")
    require(m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager" and m["runId"]==PRIOR_RUN
            and m["sourceCommit"]==PRIOR_COMMIT and m["newCraftingChecksPassed"] is True and not m["validationErrors"],
            "Prior crafting result was not the accepted run")
    require(m["candidateJars"][0]["sha256"]==JAR_SHA and m["candidateJars"][0]["bytes"]==JAR_BYTES,"Prior JAR differs")
    listed=set()
    for line in (PRIOR/"SHA256SUMS.txt").read_text().splitlines():
        sha,name=line.split("  ",1);relative=Path(name);p=PRIOR/relative
        require(not relative.is_absolute() and ".." not in relative.parts and name not in listed,"Invalid prior evidence path")
        require(relative.parts[0] in {"candidate-jar","results","logs","screenshots","inputs","prior-green","manifest.json","README.md"},"Unapproved prior evidence category")
        require(p.is_file() and not p.is_symlink() and not any(x.is_symlink() for x in p.parents) and digest(p)==sha,"Original prior checksum differs")
        listed.add(name)
    require(len(listed)==320 and listed=={p.relative_to(PRIOR).as_posix() for p in PRIOR.rglob("*") if p.is_file() and p!=PRIOR/"SHA256SUMS.txt"},
            "Prior bundle has missing or unlisted files")
    return {"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"manifestSha256":PRIOR_MANIFEST,
            "sameProductionJar":True,"verifiedFiles":len(listed),
            "scope":"Completed beta.3 crafting/normal/compact/server-generation evidence retained unchanged; its nested prior results keep their original runs and JAR versions"}

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard free GitHub-hosted execution only")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository/branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1,"Expected one production candidate")
    reused=validate_prior(jars[0])
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    os.environ["LRM_EXPECTED_SHA256"]=JAR_SHA
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=survival\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable original Loot Manager fresh chest fixture\n")
    report=lifecycle.REPORT
    report.update({"scope":"Native first opening of matched fresh synthetic chests before source disable, while disabled and after backup rollback",
                   "candidateSha256":JAR_SHA,"reusedCraftingEvidence":reused,"previousPassingCasesRerun":False,
                   "compactScreenshotsRepeated":False,"recipeChecksRepeated":False,"fixtureInventoryGrants":0,"matchedLootSeed":42})
    proc=stream=None
    try:
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer","chests",False)
        lifecycle.await_file(COORD/"server-ready-chests.json",proc,240)
        lifecycle.client("chests")
        require(read(COORD/"server-chests.json")["passed"] is True,"Actual dedicated-server chest opening did not finish")
        lifecycle.stop_server(proc,stream,"chests");proc=stream=None
        report["passed"]=True
    except BaseException as failure:
        report["failure"]=str(failure);raise
    finally:
        if proc:
            try:lifecycle.stop_server(proc,stream,"chests")
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"chests-orchestration.json",report)
    print("Native fresh chest opening, selective source disable, retained control and rollback passed on exact beta.3",flush=True)

if __name__=="__main__":main()
