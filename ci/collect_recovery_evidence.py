#!/usr/bin/env python3
"""Preserve original recovery captures and the complete unchanged prior green bundle."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/"recovery-evidence"
COORD=ROOT/"compat-coordination"
RUN=os.environ.get("GITHUB_RUN_ID","unknown")
COMMIT=os.environ.get("GITHUB_SHA","unknown")
PRIOR_RUN="46848893416"
PRIOR_COMMIT="412349165c67ffaf3ab8196a3120b419b8591ece"
EXPECTED_SHA="1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d"
PHASES=("recovery-interrupt","recovery-restart")
SCENARIOS=(
    "00-selective-disable-preview","01-selectively-disabled-entry","02-unrelated-recipe-preserved",
    "03-restoration-preview","04-interrupted-restore-screen","05-interrupted-connection-lost",
    "06-recovered-source-disabled","07-recovered-same-pool","08-unrelated-source-preserved",
    "09-unrelated-recipe-after-recovery","10-restoration-retry-preview","11-restoration-retry-applied")
FILES=[]
ERRORS=[]

def require(ok,message):
    if not ok:raise ValueError(message)
def read(path):return json.loads(path.read_text())
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def copy(src,relative):
    require(src.is_file() and not src.is_symlink(),"Only original regular files may be collected")
    dst=OUT/relative
    require(not relative.is_absolute() and ".." not in relative.parts and not dst.exists(),"Invalid or duplicate evidence path")
    dst.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(src,dst)
    record={"path":relative.as_posix(),"bytes":dst.stat().st_size,"sha256":digest(dst),"copiedWithoutModification":True}
    FILES.append(record)
    return record

def provenance(d):
    require(d["sourceCommit"]==COMMIT and d["runId"]==RUN,"Current report provenance differs")

def unchanged(before,after):
    for key in ("recipes","unrelatedLootCodecHash","siblingEntryHash"):
        require(before[key]==after[key],"Unrelated resource changed: "+key)
    require(before["actualLoot"]["unrelated"]==after["actualLoot"]["unrelated"]=={"minecraft:diamond":64},
            "Other source of the same item changed")

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true","Hosted collector only")
    require(not OUT.exists(),"Refusing to overwrite original evidence")
    OUT.mkdir()
    candidates=[copy(p,Path("candidate-jar")/p.name) for p in sorted((ROOT/"build/libs").glob("*.jar")) if not p.name.endswith("-sources.jar")]
    reused=None
    try:
        prior=ROOT/"prior-green-evidence"
        m=read(prior/"manifest.json")
        require(m["runId"]==PRIOR_RUN and m["sourceCommit"]==PRIOR_COMMIT
                and m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager"
                and m["newStackChecksPassed"] is True and not m["validationErrors"],"Previous complete green identity differs")
        require(len(candidates)==1 and candidates[0]["sha256"]==m["candidateJars"][0]["sha256"]==EXPECTED_SHA
                and candidates[0]["bytes"]==99765,"Candidate differs from tested beta.2")
        prefix=Path("prior-green")/(PRIOR_RUN+"-attempt-1")
        for line in (prior/"SHA256SUMS.txt").read_text().splitlines():
            sha,name=line.split("  ",1);rel=Path(name)
            require(not rel.is_absolute() and ".." not in rel.parts,"Invalid previous evidence path")
            require(rel.parts[0] in {"candidate-jar","results","logs","screenshots","inputs","prior-green","before-fix","manifest.json","README.md"},
                    "Unexpected previous evidence category")
            require(not any(p.is_symlink() for p in (prior/rel).parents) and not (prior/rel).is_symlink(),"Previous evidence contains a symlink")
            require(digest(prior/rel)==sha,"Previous original digest differs: "+name)
            copy(prior/rel,prefix/rel)
        copy(prior/"SHA256SUMS.txt",prefix/"SHA256SUMS.txt")
        reused={"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"sameProductionJar":True,
                "manifestSha256":digest(prior/"manifest.json"),
                "scope":"Complete previously passing stack, lifecycle and regression bundle, copied unchanged; earlier jobs were not rerun"}
    except Exception as e:ERRORS.append("Reuse validation: "+str(e))
    names=["recovery-orchestration.json","disabled-checkpoint.json","prepared-boundary.json","forced-halt.json",
           "interruption-ready.json","post-halt-storage.json","recovery-hold-timeout.json","recovery-boundary-failure.json"]
    for phase in PHASES:
        names += [prefix+phase+".json" for prefix in ("server-","server-ready-","server-stopped-","identity-server-","identity-addon-client-","client-")]
    reports={}
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/recovery")/name)
            try:reports[name]=read(COORD/name)
            except Exception as e:ERRORS.append("Report validation: "+name+": "+str(e))
    inputs=ROOT/"src/compatibility/resources/data"
    for p in sorted(inputs.rglob("*.json")):
        copy(p,Path("inputs/original-public-compatibility")/p.relative_to(inputs))
    screenshots=[]
    for phase in PHASES:
        expected={c["scenarioId"]:c for c in reports.get("client-"+phase+".json",{}).get("captures",[])}
        for p in sorted((ROOT/("run-compatibility-client-"+phase)/"screenshots").glob("*.png")):
            try:
                require(p.stem in expected,"Native PNG has no scenario metadata")
                detail=expected[p.stem];provenance(detail)
                require(digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Original capture digest differs")
                require(p.read_bytes()[:8]==b"\x89PNG\r\n\x1a\n","Invalid native PNG")
                require(detail["integratedServer"] is False,"Capture was not from the separate dedicated connection")
                record=copy(p,Path("screenshots/recovery")/p.name)
                record.update({"scenarioId":p.stem,"originalCapture":detail,"sourceCommit":COMMIT,"runId":RUN,
                               "scope":"Original native client in the actual interrupted-restoration lifecycle; no injected view"})
                screenshots.append(record)
            except Exception as e:ERRORS.append("Capture validation: "+str(e))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/recovery")/p.name)
    outcomes={"compile":os.environ.get("RECOVERY_COMPILE_OUTCOME"),"scenario":os.environ.get("RECOVERY_SCENARIO_OUTCOME")}
    passed=all(v=="success" for v in outcomes.values())
    if not passed:ERRORS.append("Hosted compile/scenario did not both complete successfully")
    if passed:
        try:
            orchestration=reports["recovery-orchestration.json"];provenance(orchestration)
            require(orchestration["passed"] and orchestration["intentionalAbruptExitVerified"]
                    and orchestration["serverProcessRestartVerified"] and orchestration["clientProcessRestartVerified"],
                    "Missing abrupt stop or fresh-process proof")
            require(orchestration["previousChecksRerun"] is False and orchestration["productionRuleFilesFabricated"] is False
                    and orchestration["privateServerDataUsed"] is False,"Fixture scope differs")
            boundary=reports["prepared-boundary.json"];halt=reports["forced-halt.json"]
            disk=reports["post-halt-storage.json"];observation=reports["interruption-ready.json"]
            for d in (boundary,halt,disk,observation):provenance(d)
            require(boundary["preparedBoundaryVerified"] and boundary["journalPhase"]=="prepared"
                    and boundary["previousRuleCount"]==1 and boundary["candidateRuleCount"]==0,"Wrong prepared transaction")
            require(halt["intentionalAbnormalExit"] and halt["exitCode"]==73 and halt["normalShutdownRequested"] is False
                    and halt["pendingFutureIncomplete"] and halt["fixtureHoldTimedOut"] is False,"Wrong deliberate interruption")
            require(observation["originalCaptureComplete"] and observation["successReported"] is False
                    and observation["observedViewMode"] in ("preview","pending"),"Client incorrectly observed success")
            require(disk["preparedJournalStillPresent"] and disk["pendingPhase"]=="prepared"
                    and disk["previousRuleCount"]==1 and disk["candidateRuleCount"]==0
                    and disk["productionFilesModifiedByOrchestrator"] is False,"Missing untouched post-halt disk proof")
            require(disk["pendingSha256"]==boundary["pendingSha256"] and disk["candidateDiskSha256"]==boundary["candidateDiskSha256"]
                    and disk["preservedBackupSha256"]==boundary["backupSha256"],"Post-halt documents differ")
            require("server-stopped-recovery-interrupt.json" not in reports and "recovery-hold-timeout.json" not in reports
                    and "recovery-boundary-failure.json" not in reports,"Interruption was graceful or the fixture timed out")
            require(reports["server-stopped-recovery-restart.json"]["normalServerStoppedEvent"] is True,"Final cleanup was not normal")
            first=reports["server-recovery-interrupt.json"];second=reports["server-recovery-restart.json"]
            require("failure" not in first and first["complete"] is False,"First process should be deliberately interrupted, not reported complete")
            require(second["passed"] is True and second["complete"] is True,"Recovered server did not finish")
            checkpoint=reports["disabled-checkpoint.json"];recovered=second["startup"]
            require(boundary["backupSha256"]==checkpoint["diskRulesSha256"]==recovered["diskRulesSha256"]
                    and checkpoint["rulesHash"]==recovered["rulesHash"],"Recovery did not restore the exact prior rule")
            require(second["inventories"]==checkpoint["inventories"],"Synthetic inventory changed across restart")
            require(len(second["observations"])==2,"Recovery/retry observations missing")
            for state in (checkpoint,recovered,second["observations"][0]):
                require(state["consistent"] and state["ruleCount"]==1 and state["selectedWeight"]==0
                        and state["actualLoot"]["selected"]=={"minecraft:emerald":192},"Selective disable was not retained")
                unchanged(first["startup"],state)
            for state in (recovered,second["observations"][0]):
                require(state["recoveryAudit"]=={"event":"rollback","actor":"startup-recovery","transaction":boundary["backupId"]},
                        "Actual production startup-recovery audit missing")
            final=second["observations"][1]
            require(final["consistent"] and final["ruleCount"]==0 and final["selectedWeight"]==3
                    and final["actualLoot"]==first["startup"]["actualLoot"],"Fresh reviewed retry did not restore original behavior")
            unchanged(first["startup"],final)
            require(len(first["startup"]["recipes"])==2,"Both unrelated recipes were not checked")
            for phase in PHASES:
                provenance(reports["server-"+phase+".json"])
                client=reports["client-"+phase+".json"];provenance(client)
                require(client["passed"] is True and client["complete"] is True and client["directServerBridgeUsed"] is False
                        and client["viewInjectionUsed"] is False,"Client scenario was incomplete or substituted a server view")
                require(len(client["captures"])==len(client["plannedCaptures"])==6,"Missing phase captures")
                for kind in ("server","addon-client"):
                    identity=reports["identity-"+kind+"-"+phase+".json"];provenance(identity)
                    require(identity["status"]=="passed" and identity["minecraft"]=="1.21.1"
                            and identity["neoforge"]=="21.1.249" and identity["javaFeature"]==21,"Runtime target differs")
                    require(identity["productionJar"]["sha256"]==EXPECTED_SHA
                            and all(c["codeSourceMatchesJar"] and c["resourceBytesMatchJar"] for c in identity["classOrigins"]),
                            "Packaged runtime identity differs")
            require(len(screenshots)==12 and {s["scenarioId"] for s in screenshots}==set(SCENARIOS),"Expected twelve new native scenarios")
        except Exception as e:ERRORS.append("Recovery proof: "+str(e))
    limitations=[
        "Only original public fixture data; no private/current Unyielding inputs or full-pack parity",
        "Abrupt JVM halt during a fixture-held real prepared restoration, not physical power loss, disk failure or every interruption boundary",
        "A bounded test-only reload listener creates the interruption window; production JAR and rule/journal files are not fabricated or modified by the fixture",
        "Separate server/client JVMs over loopback TCP with one fixed offline synthetic profile",
        "Actual loot uses 64 deterministic mixed seeds and crafting uses loaded recipe assembly; these are behavior checks, not probability estimates",
        "Original interrupted screen may remain preview or show pending; its actual mode is recorded, and it must not report success",
        "Previous headless unit/GameTest evidence has logs/results and no screenshot; earlier layout demos and captures retain their actual run and scope"]
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-recovery-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,
              "candidateJars":candidates,"stepOutcomes":outcomes,"newRecoveryChecksPassed":passed and not ERRORS,
              "previousGreenEvidence":reused,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"files":FILES,"limitations":limitations}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Interrupted selective-source recovery evidence","",f"Run: {manifest['runUrl']}",f"Source: {COMMIT}","",
           f"New recovery checks passed: {manifest['newRecoveryChecksPassed']}",
           "The deliberately interrupted first server has a partial report; the restarted server must pass all recovery and retry checks.",
           "Previous green evidence is copied unchanged under prior-green/46848893416-attempt-1/.",
           "New PNGs are original native captures from this lifecycle. Headless prior checks have no screenshot.",
           "Only allowlisted synthetic reports, original screenshots, fixture inputs and logs are exported; no world/player files or raw audit logs.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {r['scenarioId']} | {r['path']} | {r['sha256']} |" for r in screenshots]
    lines += ["","## Limits",""]+["- "+s for s in limitations]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    paths=sorted(p for p in OUT.rglob("*") if p.is_file())
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in paths))
    print(json.dumps({"newRecoveryChecksPassed":manifest["newRecoveryChecksPassed"],"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Evidence validation failed")

if __name__=="__main__":main()
