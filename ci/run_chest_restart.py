#!/usr/bin/env python3
"""One clean restart of the same disposable save; unchanged accepted beta.3 package."""
from __future__ import annotations
import os
from pathlib import Path
import signal
import run_dedicated_compatibility as lifecycle
from run_native_chests import JAR_NAME,JAR_SHA,JAR_BYTES,digest

ROOT=lifecycle.ROOT;COORD=lifecycle.COORD;SERVER=lifecycle.SERVER;LOGS=lifecycle.LOGS
require=lifecycle.require;read=lifecycle.read;write=lifecycle.write
PRIOR=ROOT/"prior-chest-evidence"
PRIOR_RUN="47006972673"
PRIOR_COMMIT="a697e6e6abf0d82c76f02a4217d0ce8921cc7388"
PRIOR_MANIFEST="26a9018dec2c8b944231ec5794a9a7542a4cdaa506f7c879a9efa565afa867f0"

def validate_prior(candidate):
    require(candidate.name==JAR_NAME and candidate.stat().st_size==JAR_BYTES and digest(candidate)==JAR_SHA,
            "Production candidate must be byte-identical to accepted beta.3")
    require(digest(PRIOR/"manifest.json")==PRIOR_MANIFEST,"Accepted native chest manifest changed")
    m=read(PRIOR/"manifest.json")
    require(m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager" and m["runId"]==PRIOR_RUN
            and m["sourceCommit"]==PRIOR_COMMIT and m["newNativeChestChecksPassed"] is True and not m["validationErrors"],"Wrong prior native chest result")
    require(m["candidateJars"][0]["sha256"]==JAR_SHA and m["candidateJars"][0]["bytes"]==JAR_BYTES,"Prior production JAR differs")
    listed=set()
    for line in (PRIOR/"SHA256SUMS.txt").read_text().splitlines():
        sha,name=line.split("  ",1);relative=Path(name);p=PRIOR/relative
        require(not relative.is_absolute() and ".." not in relative.parts and name not in listed,"Invalid prior evidence path")
        require(relative.parts[0] in {"candidate-jar","results","logs","screenshots","inputs","prior-green","manifest.json","README.md"},"Unapproved prior evidence category")
        require(p.is_file() and not p.is_symlink() and not any(x.is_symlink() for x in p.parents) and digest(p)==sha,"Original prior checksum differs")
        listed.add(name)
    require(len(listed)==350 and listed=={p.relative_to(PRIOR).as_posix() for p in PRIOR.rglob("*") if p.is_file() and p!=PRIOR/"SHA256SUMS.txt"},"Prior bundle has missing or unlisted files")
    return {"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"manifestSha256":PRIOR_MANIFEST,"sameProductionJar":True,"verifiedFiles":350,
            "scope":"Entire accepted native chest/crafting/panel bundle retained unchanged; older results keep their original candidate/run scope"}

def same_save_inputs():
    world=SERVER/"hosted-compatibility-world";rules=SERVER/"config/loot_recipe_manager/rules.json"
    require((world/"level.dat").is_file() and rules.is_file(),"Normally stopped save or manager rules missing")
    regions={p.relative_to(world).as_posix():digest(p) for p in sorted((world/"region").glob("*.mca"))}
    require(regions,"Original overworld region files missing")
    return {"worldDirectory":world.relative_to(ROOT).as_posix(),"levelDatSha256":digest(world/"level.dat"),
            "overworldRegionSha256":regions,"diskRulesSha256":digest(rules),"rawWorldOrPlayerFilesExported":False}

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard free GitHub-hosted execution only")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository/branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1,"Expected one production candidate");reused=validate_prior(jars[0])
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    prior_states={s["stage"]:s["state"] for s in read(PRIOR/"results/chests/server-chests.json")["states"]}
    reference={"sourceRunId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"candidateSha256":JAR_SHA,
               "selected":prior_states["disabled-selected"],"control":prior_states["disabled-control"],"scope":"Existing exact native evidence; no baseline/rollback matrix rerun"}
    write(COORD/"approved-chest-reference.json",reference)
    os.environ["LRM_EXPECTED_SHA256"]=JAR_SHA
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=survival\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable original Loot Manager normal restart fixture\n")
    report=lifecycle.REPORT
    report.update({"scope":"One native selective disable, normal dedicated stop, same save reopened, two native first opens after restart",
                   "candidateSha256":JAR_SHA,"reusedNativeChestEvidence":reused,"previousPassingCasesRerun":False,
                   "baselineDisableRollbackMatrixRepeated":False,"recipeChecksRepeated":False,"compactScreenshotsRepeated":False,
                   "fixtureInventoryGrants":0,"matchedLootSeed":42})
    phase="chest-save";proc=stream=None
    try:
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer",phase,False)
        lifecycle.await_file(COORD/("server-ready-"+phase+".json"),proc,240);lifecycle.client(phase)
        require(read(COORD/("server-"+phase+".json"))["passed"] is True,"Native source save did not finish")
        lifecycle.stop_server(proc,stream,phase);proc=stream=None
        retained=same_save_inputs();checkpoint=read(COORD/"chest-restart-checkpoint.json")
        require(retained["diskRulesSha256"]==checkpoint["savedState"]["diskRulesSha256"],"Normal shutdown changed the saved manager override")
        report["normalStopSaveInputs"]=retained
        phase="chest-restart"
        require(same_save_inputs()==retained,"Save inputs changed between normal stop and relaunch")
        proc,stream=lifecycle.launch("runDedicatedCompatibilityServer",phase,False)
        ready=lifecycle.await_file(COORD/("server-ready-"+phase+".json"),proc,240)
        require(ready["startup"]["diskRulesSha256"]==retained["diskRulesSha256"],"New server did not load the saved exact rule file")
        # Run 47019364840's second client failed inside FML's early DisplayWindow
        # with FileSystemNotFoundException, before mod initialization/gameplay.
        # Use NeoForge's documented launch workaround only in this disposable client.
        # https://docs.neoforged.net/user/docs/faq/#early-display-errors
        fml=ROOT/("run-compatibility-client-"+phase)/"config/fml.toml"
        require(not fml.exists(),"Never overwrite an existing client loader config")
        fml.parent.mkdir(parents=True,exist_ok=True);fml.write_text("earlyWindowControl = false\n")
        report["renderedClientLaunchWorkaround"]={"phase":phase,"setting":"earlyWindowControl","value":False,
            "reason":"Observed early DisplayWindow FileSystemNotFoundException before gameplay in run 47019364840",
            "source":"https://docs.neoforged.net/user/docs/faq/#early-display-errors","preLaunchConfigSha256":digest(fml),
            "scope":"Only the disposable post-restart client; no production/server config or dependency change; early-window behavior is outside this result"}
        lifecycle.client(phase);require(read(COORD/("server-"+phase+".json"))["passed"] is True,"Post-restart native chest check did not finish")
        lifecycle.stop_server(proc,stream,phase);proc=stream=None
        first=read(COORD/"identity-server-chest-save.json");second=read(COORD/"identity-server-chest-restart.json")
        a=read(COORD/"identity-addon-client-chest-save.json");b=read(COORD/"identity-addon-client-chest-restart.json")
        require(first["processSession"]!=second["processSession"] and a["processSession"]!=b["processSession"],"Server/client JVMs were not restarted")
        require(len({x["processSession"] for x in (first,second,a,b)})==4,"Expected four distinct server/client processes")
        require(read(COORD/"server-chest-save.json")["actorId"]==read(COORD/"server-chest-restart.json")["actorId"],"Synthetic player identity changed")
        report.update({"sameSaveReopened":True,"serverProcessRestartVerified":True,"clientProcessRestartVerified":True,"passed":True})
    except BaseException as failure:report["failure"]=str(failure);raise
    finally:
        if proc:
            try:lifecycle.stop_server(proc,stream,phase)
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if proc.poll() is None:os.killpg(proc.pid,signal.SIGTERM)
        write(COORD/"chest-restart-orchestration.json",report)
    print("Saved selective override survived normal dedicated restart and governed native fresh chest opening on unchanged beta.3",flush=True)

if __name__=="__main__":main()
