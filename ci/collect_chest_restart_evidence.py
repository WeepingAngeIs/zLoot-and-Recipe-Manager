#!/usr/bin/env python3
"""Preserve original narrow restart evidence and accepted previous captures unchanged."""
from __future__ import annotations
import json
import os
from pathlib import Path
import shutil
from run_chest_restart import ROOT,COORD,PRIOR,PRIOR_RUN,JAR_NAME,JAR_SHA,JAR_BYTES,digest,read,require,validate_prior

OUT=ROOT/"chest-restart-evidence"
RUN=os.environ.get("GITHUB_RUN_ID","unknown");COMMIT=os.environ.get("GITHUB_SHA","unknown")
FILES=[];ERRORS=[]
PHASES=("chest-save","chest-restart")
SCENARIOS={"chest-save":["00-saved-source-entry"],"chest-restart":["01-restarted-source-entry","02-restart-unopened-world","03-restart-selected-open","04-restart-control-open"]}
STABLE=("rules","diskRulesSha256","rulesHash","ruleCount","selectedWeight","selectedQuality","selectedLoadedTableSha256",
        "controlLoadedTableSha256","originalLootResourcesSha256","originalRecipeResourcesSha256","loadedRecipeIdsSha256","editorLockedReason","pendingJournal")

def copy(src,relative):
    require(src.is_file() and not src.is_symlink(),"Only original regular files may be collected")
    require(not relative.is_absolute() and ".." not in relative.parts,"Invalid evidence path")
    dst=OUT/relative;require(not dst.exists(),"Duplicate evidence file");dst.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(src,dst)
    d={"path":relative.as_posix(),"bytes":dst.stat().st_size,"sha256":digest(dst),"copiedWithoutModification":True};FILES.append(d);return d
def provenance(d):require(d["runId"]==RUN and d["sourceCommit"]==COMMIT,"New evidence provenance differs")
def same_saved(saved,current):
    for key in STABLE:require(saved[key]==current[key],"Persisted effective state differs: "+key)

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true","Hosted collector only");require(not OUT.exists(),"Never overwrite original evidence");OUT.mkdir()
    candidates=[copy(p,Path("candidate-jar")/p.name) for p in sorted((ROOT/"build/libs").glob("*.jar")) if not p.name.endswith("-sources.jar")]
    reused=None
    try:
        require(len(candidates)==1,"Expected exactly one production candidate");reused=validate_prior(OUT/candidates[0]["path"])
        prefix=Path("prior-green")/(PRIOR_RUN+"-attempt-1")
        for p in sorted(PRIOR.rglob("*")):
            if p.is_file():copy(p,prefix/p.relative_to(PRIOR))
        reused["artifactPath"]=prefix.as_posix()
    except Exception as failure:ERRORS.append("Prior evidence: "+str(failure))
    names=["chest-restart-orchestration.json","chest-restart-checkpoint.json","approved-chest-reference.json"]
    for phase in PHASES:names += [f"{prefix}{phase}.json" for prefix in ("server-ready-","server-stopped-","server-","client-","identity-server-","identity-addon-client-")]
    reports={}
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/chest-restart")/name)
            try:reports[name]=read(COORD/name)
            except Exception as failure:ERRORS.append("Report "+name+": "+str(failure))
    screenshots=[]
    for phase in PHASES:
        client=reports.get("client-"+phase+".json",{});details={c["scenarioId"]:c for c in client.get("captures",[])}
        for p in sorted((ROOT/("run-compatibility-client-"+phase)/"screenshots").glob("*.png")):
            record=copy(p,Path("screenshots/chest-restart")/p.name)
            try:
                detail=details[p.stem];provenance(detail)
                require(p.stem in SCENARIOS[phase] and digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Capture identity differs")
                data=p.read_bytes();require(data[:8]==b"\x89PNG\r\n\x1a\n" and int.from_bytes(data[16:20],"big")==1280 and int.from_bytes(data[20:24],"big")==720,"Wrong native capture dimensions")
                require(not detail["integratedServer"] and detail["guiWidth"]==640 and detail["guiHeight"]==360,"Wrong native client scope")
                if p.stem.endswith("-entry"):
                    v=detail["nativeRestartEditorView"]
                    require(v["mode"]=="entry" and v["weightInput"]["value"]==0 and "disabled by manager" in json.dumps(v),"Native editor does not show the saved restriction")
                elif p.stem.endswith("-world"):require(detail["unopenedWorldView"] is True,"Missing original reopened-save world view")
                else:require(detail["nativeChestState"]["screenClass"]=="net.minecraft.client.gui.screens.inventory.ContainerScreen","Missing actual native chest screen")
                record.update({"scenarioId":p.stem,"phase":phase,"runId":RUN,"sourceCommit":COMMIT,"originalCapture":detail,
                               "scope":"Original native client connected to its separate dedicated server; saved override or first open after normal restart"});screenshots.append(record)
            except Exception as failure:
                record["scope"]="Original partial diagnostic, not passing evidence";ERRORS.append("Capture: "+str(failure))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/chest-restart")/p.name)
    inputs=ROOT/"src/compatibility/resources/data"
    for p in sorted(inputs.rglob("*.json")):copy(p,Path("inputs/original-public-compatibility")/p.relative_to(inputs))
    fml=ROOT/"run-compatibility-client-chest-restart/config/fml.toml"
    if fml.is_file():copy(fml,Path("inputs/disposable-client-launch/fml.toml"))
    outcomes={k:os.environ.get("RESTART_"+k.upper()+"_OUTCOME") for k in ("compile","prior","scenario")}
    if not all(x=="success" for x in outcomes.values()):ERRORS.append("Hosted compile, prior reuse and narrow restart did not all pass")
    try:
        for name,d in reports.items():
            if name!="approved-chest-reference.json":provenance(d)
        checkpoint=reports["chest-restart-checkpoint.json"];saved=checkpoint["savedState"]
        require(saved["ruleCount"]==1 and saved["selectedWeight"]==0 and saved["selectedQuality"]==0
                and not saved["pendingJournal"] and not saved["editorLockedReason"],"Saved selective override is not settled")
        rule=saved["rules"][0]
        require(rule["domain"]=="loot_table" and rule["source"]=="loot_recipe_manager_compat:selected" and rule["path"]=="pools/0/entries/0"
                and rule["action"]=="disable","Wrong saved source override")
        servers=[reports["server-"+phase+".json"] for phase in PHASES]
        clients=[reports["client-"+phase+".json"] for phase in PHASES]
        identities=[]
        for index,phase in enumerate(PHASES):
            server=servers[index];client=clients[index]
            require(server["passed"] and server["complete"] and client["passed"] and client["complete"],"Incomplete normal restart phase")
            require(not client["directServerBridgeUsed"] and not client["viewInjectionUsed"],"Client bypassed native server views")
            require(client["plannedCaptures"]==SCENARIOS[phase] and [c["scenarioId"] for c in client["captures"]]==SCENARIOS[phase],"Original capture sequence differs")
            require(server["fixtureInventoryGrants"]==0 and server["directLootGenerationCalls"]==0,"Unexpected item supply or direct generation")
            require(server["actorId"]==checkpoint["actorId"] and server["inventorySha256"]==checkpoint["inventorySha256"],"Saved player identity or empty inventory changed")
            require(reports["server-stopped-"+phase+".json"]["normalServerStoppedEvent"] is True,"Missing normal server stop")
            for kind in ("server","addon-client"):
                d=reports["identity-"+kind+"-"+phase+".json"];identities.append(d)
                require(d["status"]=="passed" and d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Wrong runtime target")
                require(d["productionJar"]=={"file":JAR_NAME,"bytes":JAR_BYTES,"sha256":JAR_SHA},"Runtime package differs")
                require(all(x["codeSourceMatchesJar"] and x["resourceBytesMatchJar"] for x in d["classOrigins"]),"Packaged class identity failed")
            require(len(client["restartEditorStates"])==1 and len(server["states"])==(1 if index==0 else 3),"Unexpected editor/server state count")
            editor=client["restartEditorStates"][0];provenance(editor);same_saved(saved,editor["serverState"])
            v=editor["selectedEntryView"];text=json.dumps(v)
            require(v["mode"]=="entry" and v["weightInput"]["value"]==0 and "disabled by manager" in text
                    and "loot_recipe_manager_compat:selected" in text and "pools/0/entries/0" in text,"Native editor targets the wrong state/source")
            require(v["version"]==editor["serverState"]["serverRevision"] and editor["serverState"]==server["states"][0]["state"],"Native editor/server revision mismatch")
            require(editor["inventorySha256"]==checkpoint["inventorySha256"] and client["captures"][0]["nativeRestartEditorView"]==v,"Screenshot-time editor state or inventory differs")
        require(len({i["processSession"] for i in identities})==4,"Server/client processes were not fully restarted")
        first,second=servers;a,b=clients
        require(first["containerPlacements"]==2 and second["containerPlacements"]==0,"Saved chests were recreated")
        require(not first["containerOpenEvents"] and a["nativeChestUseCount"]==0 and not a["chestStates"],"First-open matrix was repeated before shutdown")
        require(first["startup"]["ruleCount"]==0 and second["startup"]["ruleCount"]==1,"Wrong initial or reopened rule count")
        same_saved(saved,second["startup"])
        for key in ("controlLoadedTableSha256","originalLootResourcesSha256","originalRecipeResourcesSha256","loadedRecipeIdsSha256"):
            require(first["startup"][key]==saved[key]==second["startup"][key],"Unrelated resource changed across save/restart")
        require(a["nativeScreenMouseHits"]==3 and b["nativeScreenMouseHits"]==1,"Unexpected native editor mutations in the narrow phases")
        before=first["unopenedWitnesses"];after=second["unopenedWitnesses"]
        require(len(before)==4 and len(after)==4 and len(checkpoint["unopenedChests"])==2,"Missing unopened persistence witnesses")
        stages=["restart-selected","restart-control"]
        for i,stage in enumerate(stages):
            raw=checkpoint["unopenedChests"][i]
            require(raw["stage"]==stage and raw["seed"]==42 and not raw["hasResolvedItems"],"Checkpoint container was not fresh")
            for witness,when in ((before[i],"initial-placement"),(before[i+2],"before-normal-stop"),(after[i],"reopened-save"),(after[i+2],"immediately-before-native-open")):
                provenance(witness);require(witness["stage"]==stage and witness["when"]==when and witness["raw"]==raw,"Unopened saved container/table/seed changed")
        require(b["nativeChestUseCount"]==2 and [x["stage"] for x in b["nativeChestUseInputs"]]==stages,"Exactly two native post-restart use inputs required")
        events=second["containerOpenEvents"]
        require([x["stage"] for x in events]==stages==[x["stage"] for x in b["chestStates"]]==[x["stage"] for x in second["states"][1:]],"Native post-restart opening sequence differs")
        reference=reports["approved-chest-reference.json"]
        prior_states={x["stage"]:x["state"] for x in read(PRIOR/"results/chests/server-chests.json")["states"]}
        require(reference["sourceRunId"]==PRIOR_RUN and reference["candidateSha256"]==JAR_SHA
                and reference["selected"]==prior_states["disabled-selected"] and reference["control"]==prior_states["disabled-control"],"Reference was not the approved exact native evidence")
        for i,(server,client,event,use,cap) in enumerate(zip(second["states"][1:],b["chestStates"],events,b["nativeChestUseInputs"],b["captures"][2:])):
            for d in (server,client,event,use):provenance(d)
            require(use["renderedHitResultUsed"] and not use["hitResultInjected"] and not use["directMenuOpen"]
                    and use["inputPath"]=="KeyMapping.click(options.keyUse.getKey())" and use["distance"]<4.5,"Non-native or out-of-reach use")
            require(event["lootTableConsumed"] and event["menuClass"]=="net.minecraft.world.inventory.ChestMenu" and event["eventClass"].endswith("PlayerContainerEvent$Open"),"Missing ordinary native server opening event")
            s=server["state"];c=client["state"];same_saved(saved,s["serverState"])
            for key in ("slots","counts","inventorySha256","carried"):require(s[key]==c[key]==cap["nativeChestState"][key],"Server/client/original capture slot state differs")
            require(s["inventorySha256"]==checkpoint["inventorySha256"] and s["carried"]=={"item":"minecraft:air","count":0},"Player inventory/cursor changed")
            require(s["position"]==event["position"]==use["position"]==cap["chestPosition"]==checkpoint["unopenedChests"][i]["position"],"Actual opened container was not the persisted one")
            expected=reference["selected" if i==0 else "control"]
            require(s["seed"]==42 and s["lootTableConsumed"] and s["slots"]==expected["slots"] and s["counts"]==expected["counts"],"Saved override/control did not match approved native behavior")
        orchestration=reports["chest-restart-orchestration.json"]
        require(orchestration["passed"] and orchestration["sameSaveReopened"] and orchestration["serverProcessRestartVerified"] and orchestration["clientProcessRestartVerified"],"Normal same-save process restart missing")
        require(orchestration["normalStopSaveInputs"]["diskRulesSha256"]==saved["diskRulesSha256"]
                and orchestration["normalStopSaveInputs"]["overworldRegionSha256"] and not orchestration["normalStopSaveInputs"]["rawWorldOrPlayerFilesExported"],"Same-save persistence record differs")
        require(not orchestration["previousPassingCasesRerun"] and not orchestration["baselineDisableRollbackMatrixRepeated"]
                and not orchestration["recipeChecksRepeated"] and not orchestration["compactScreenshotsRepeated"],"Completed matrix was repeated")
        workaround=orchestration["renderedClientLaunchWorkaround"]
        require(workaround["phase"]=="chest-restart" and workaround["setting"]=="earlyWindowControl" and workaround["value"] is False,
                "Unreported fixture launch configuration")
        import tomllib
        require(tomllib.loads(fml.read_text())["earlyWindowControl"] is False,"Expected documented disposable-client early-window workaround")
        require(len(screenshots)==5,"Missing original narrow restart captures")
    except Exception as failure:ERRORS.append("Normal restart validation: "+str(failure))
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-chest-restart-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,"candidateJars":candidates,"stepOutcomes":outcomes,
              "newNormalChestRestartChecksPassed":not ERRORS,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"reusedNativeChestEvidence":reused,"files":FILES,
              "limitations":["One normally saved selective override on the existing synthetic tables; same disposable save and synthetic identity; no private/full-pack parity",
                             "Two original containers placed only before shutdown remain unresolved until their first native use after restart; fixed seed 42 and zero luck; no probability estimate",
                             "Only the setup edit and post-restart entry/chest views are new captures; previous before/disable/rollback, recipe and compact evidence is reused unchanged",
                             "The disposable post-restart client has NeoForge earlyWindowControl=false after the observed bootstrap failure in run 47019364840; this is gameplay evidence, not early-window verification",
                             "Normal process shutdown/relaunch is proved by logs, identities and save hashes; no screenshot claims to depict shutdown itself",
                             "Previous headless checks have logs/results and no screenshot; earlier visual demos, failed parents and beta.2 evidence retain original run/package scope"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Saved loot override after normal dedicated-server restart","",f"Run: {manifest['runUrl']}",f"Tested commit: {COMMIT}","",
           f"New normal restart checks passed: {manifest['newNormalChestRestartChecksPassed']}",f"Exact candidate: {JAR_NAME}; {JAR_BYTES} bytes; SHA-256 {JAR_SHA}","",
           "Five original native captures: saved editor, reopened editor, unopened world target, restricted fresh chest and unaffected control.",
           "Actual persisted rules and loaded table hashes match across a normal dedicated stop and new JVMs; no world/player files, raw audit logs, credentials or external assets are exported.",
           "The complete accepted prior native chest/crafting/panel bundle is retained unchanged.","","| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {c['scenarioId']} | {c['path']} | {c['sha256']} |" for c in screenshots]
    lines += ["","## Scope",""]+["- "+s for s in manifest["limitations"]]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in sorted(OUT.rglob("*")) if p.is_file()))
    print(json.dumps({"newNormalChestRestartChecksPassed":not ERRORS,"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Normal chest restart evidence validation failed")

if __name__=="__main__":main()
