#!/usr/bin/env python3
"""Hosted-only abrupt-stop recovery through an actual reviewed client restoration."""
from __future__ import annotations
import hashlib
import os
from pathlib import Path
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
PRIOR_RUN="46848893416"
PRIOR_COMMIT="412349165c67ffaf3ab8196a3120b419b8591ece"
EXPECTED_SHA="1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d"

def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()

def await_marker(name,processes,budget):
    deadline=time.monotonic()+budget
    while not (COORD/name).is_file():
        require(all(p.poll() is None for p in processes),"A fixture process exited before "+name)
        require(time.monotonic()<deadline,"Timed out waiting for "+name)
        for filename in ("recovery-hold-timeout.json","recovery-boundary-failure.json"):
            require(not (COORD/filename).exists(),"Recovery boundary failed: "+filename)
        for phase in ("recovery-interrupt","recovery-restart"):
            p=COORD/("server-"+phase+".json")
            if p.is_file():require("failure" not in read(p),"Server reported failure: "+str(read(p).get("failure")))
        time.sleep(0.2)
    return read(COORD/name)

def await_intentional_stop(proc):
    deadline=time.monotonic()+60
    while proc.poll() is None:
        require(time.monotonic()<deadline,"Disposable server did not stop after intentional halt")
        time.sleep(0.2)
    require(proc.returncode!=0,"Intentional abrupt Java halt unexpectedly reported normal Gradle exit")
    marker=read(COORD/"forced-halt.json")
    require(marker["intentionalAbnormalExit"] is True and marker["exitCode"]==73
            and marker["normalShutdownRequested"] is False and marker["pendingFutureIncomplete"] is True
            and marker["fixtureHoldTimedOut"] is False,"Wrong interruption boundary")
    require(not (COORD/"server-stopped-recovery-interrupt.json").exists(),"Graceful shutdown would invalidate the abrupt-stop proof")
    log=(LOGS/"server-recovery-interrupt-launch.log").read_text()
    require("non-zero exit value 73" in log,"Hosted launcher did not observe the exact deliberate Java exit code")

def post_halt_storage():
    directory=SERVER/"config/loot_recipe_manager"
    pending=read(directory/"pending.json");rules=read(directory/"rules.json")
    boundary=read(COORD/"prepared-boundary.json")
    require(pending["phase"]=="prepared" and len(pending["previous"]["rules"])==1
            and rules["rules"]==[],"Interrupted prepared transaction was not retained on disk")
    require(digest(directory/"pending.json")==boundary["pendingSha256"]
            and digest(directory/"rules.json")==boundary["candidateDiskSha256"],"Disk state changed after abrupt stop")
    backup=directory/"backups"/(pending["backupId"]+".json")
    require(digest(backup)==boundary["backupSha256"],"Preserved disabled snapshot differs")
    write(COORD/"post-halt-storage.json",{
        "sourceCommit":os.environ["GITHUB_SHA"],"runId":os.environ["GITHUB_RUN_ID"],
        "preparedJournalStillPresent":True,"pendingPhase":"prepared","previousRuleCount":1,"candidateRuleCount":0,
        "pendingSha256":digest(directory/"pending.json"),"candidateDiskSha256":digest(directory/"rules.json"),
        "preservedBackupSha256":digest(backup),"productionFilesModifiedByOrchestrator":False})

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true" and os.environ.get("RUNNER_ENVIRONMENT")=="github-hosted","Standard free GitHub-hosted execution only")
    require(os.environ.get("GITHUB_REPOSITORY")=="WeepingAngeIs/zLoot-and-Recipe-Manager"
            and os.environ.get("GITHUB_REF_NAME")=="codex/loot-recipe-manager-20261130","Wrong authorized repository/branch")
    require(not COORD.exists() and not SERVER.exists(),"Refusing existing fixture state")
    prior=read(ROOT/"prior-green-evidence/manifest.json")
    require(prior["runId"]==PRIOR_RUN and prior["sourceCommit"]==PRIOR_COMMIT
            and prior["newStackChecksPassed"] is True and not prior["validationErrors"],"Wrong previous green evidence")
    jars=[p for p in (ROOT/"build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    require(len(jars)==1 and digest(jars[0])==EXPECTED_SHA==prior["candidateJars"][0]["sha256"]
            and jars[0].stat().st_size==99765==prior["candidateJars"][0]["bytes"],"Candidate differs from the verified beta.2 archive")
    os.environ["LRM_EXPECTED_SHA256"]=EXPECTED_SHA
    COORD.mkdir();LOGS.mkdir(exist_ok=True);SERVER.mkdir()
    write(COORD/"fixture-marker.json",{"run":os.environ["GITHUB_RUN_ID"],"commit":os.environ["GITHUB_SHA"]})
    (SERVER/"eula.txt").write_text("eula=true\n")
    (SERVER/"server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=25568\nonline-mode=false\nenforce-secure-profile=false\n"
        "level-name=hosted-compatibility-world\nlevel-seed=20261202\nlevel-type=minecraft\\:flat\n"
        "generate-structures=false\ngamemode=creative\ndifficulty=peaceful\nspawn-protection=0\n"
        "view-distance=2\nsimulation-distance=2\nmax-players=1\nop-permission-level=2\n"
        "enable-rcon=false\nenable-query=false\nallow-flight=true\nmotd=Disposable original Loot Manager recovery fixture\n")
    report=lifecycle.REPORT
    report.update({"scope":"New interrupted-restore recovery with a non-empty previous selective rule; original published inputs only",
                   "candidateSha256":EXPECTED_SHA,"previousGreenRun":PRIOR_RUN,"previousChecksRerun":False,
                   "productionRuleFilesFabricated":False})
    server=server_stream=client=client_stream=None
    phase="recovery-interrupt"
    try:
        server,server_stream=lifecycle.launch("runDedicatedCompatibilityServer",phase,False)
        await_marker("server-ready-"+phase+".json",[server],240)
        client,client_stream=lifecycle.launch("runDedicatedCompatibilityClient",phase,True)
        observed=await_marker("interruption-ready.json",[server,client],300)
        require(observed["originalCaptureComplete"] is True and observed["successReported"] is False,"Original client observation missing")
        write(COORD/"force-fixture-halt.json",{"sourceCommit":os.environ["GITHUB_SHA"],"runId":os.environ["GITHUB_RUN_ID"],
              "scope":"Only this disposable server JVM, after the original native capture","requestedExitCode":73})
        await_intentional_stop(server)
        server_stream.close();lifecycle.copy_logs(SERVER,"server-"+phase);server=server_stream=None
        post_halt_storage()
        lifecycle.await_exit(client,90)
        first_client=read(COORD/("client-"+phase+".json"))
        require(first_client["passed"] is True and first_client["complete"] is True,"Original client did not observe the intended disconnection")
        client_stream.close();lifecycle.copy_logs(ROOT/("run-compatibility-client-"+phase),"client-"+phase);client=client_stream=None
        phase="recovery-restart"
        server,server_stream=lifecycle.launch("runDedicatedCompatibilityServer",phase,False)
        await_marker("server-ready-"+phase+".json",[server],240)
        lifecycle.client(phase)
        result=read(COORD/("server-"+phase+".json"))
        require(result["passed"] is True and result["complete"] is True,"Recovered server checks incomplete")
        lifecycle.stop_server(server,server_stream,phase);server=server_stream=None
        a=read(COORD/"identity-server-recovery-interrupt.json");b=read(COORD/"identity-server-recovery-restart.json")
        ca=read(COORD/"identity-addon-client-recovery-interrupt.json");cb=read(COORD/"identity-addon-client-recovery-restart.json")
        require(a["processSession"]!=b["processSession"] and ca["processSession"]!=cb["processSession"],"Fresh server/client JVMs not established")
        report.update({"intentionalAbruptExitVerified":True,"serverProcessRestartVerified":True,"clientProcessRestartVerified":True,"passed":True})
    except BaseException as failure:
        report["failure"]=str(failure)
        raise
    finally:
        if client:
            if client.poll() is None:os.killpg(client.pid,signal.SIGTERM)
            if client_stream:client_stream.close()
            lifecycle.copy_logs(ROOT/("run-compatibility-client-recovery-interrupt"),"client-recovery-interrupt")
        if server:
            try:lifecycle.stop_server(server,server_stream,phase)
            except Exception as cleanup:
                report["cleanupFailure"]=str(cleanup)
                if server.poll() is None:os.killpg(server.pid,signal.SIGTERM)
        write(COORD/"recovery-orchestration.json",report)
    print("Interrupted selective-source restoration recovered and verified in fresh processes",flush=True)

if __name__=="__main__":main()
