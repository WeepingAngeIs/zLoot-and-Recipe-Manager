#!/usr/bin/env python3
"""Keep originals and reconcile one native restore against the accepted exact-JAR baseline."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil
import tomllib
from run_nested_restore import ROOT,COORD,PRIOR,PRIOR_RUN,LOWER,PHASE,JAR_NAME,JAR_SHA,JAR_BYTES,TARGET,digest,read,require,validate_prior,approved_inputs,approved_reference

OUT=ROOT/"nested-restore-evidence"
RUN=os.environ.get("GITHUB_RUN_ID","unknown");COMMIT=os.environ.get("GITHUB_SHA","unknown")
FILES=[];ERRORS=[]
CHILD="loot_recipe_manager_compat:selected";CONTROL="loot_recipe_manager_compat:unrelated"
STAGES=["restored-selected","restored-control"]
SCENARIOS=["00-disabled-reference","01-restore-preview","02-restored-reference","03-restored-unopened-world","04-restored-selected-open","05-restored-control-open"]

def copy(src,relative):
    require(src.is_file() and not src.is_symlink(),"Only original regular evidence files may be copied")
    require(not relative.is_absolute() and ".." not in relative.parts,"Invalid evidence path")
    dst=OUT/relative;require(not dst.exists(),"Duplicate evidence file")
    dst.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(src,dst)
    d={"path":relative.as_posix(),"bytes":dst.stat().st_size,"sha256":digest(dst),"copiedWithoutModification":True};FILES.append(d);return d

def provenance(d):require(d["runId"]==RUN and d["sourceCommit"]==COMMIT,"New evidence provenance differs")

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true","Hosted collector only")
    require(not OUT.exists(),"Refusing to overwrite original evidence");OUT.mkdir()
    candidates=[copy(p,Path("candidate-jar")/p.name) for p in sorted((ROOT/"build/libs").glob("*.jar")) if not p.name.endswith("-sources.jar")]
    reused=None
    try:
        require(len(candidates)==1,"Expected exactly one candidate")
        reused=validate_prior(OUT/candidates[0]["path"]);prefix=Path("prior-green")/(PRIOR_RUN+"-attempt-1")
        for p in sorted(PRIOR.rglob("*")):
            if p.is_file():copy(p,prefix/p.relative_to(PRIOR))
        reused["artifactPath"]=prefix.as_posix()
    except Exception as failure:ERRORS.append("Prior evidence: "+str(failure))
    reports={}
    names=["nested-restore-orchestration.json","nested-inputs.json","nested-restore-reference.json"]+[x+PHASE+".json" for x in
           ("server-ready-","server-","server-stopped-","client-","identity-server-","identity-addon-client-")]
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/nested-restore")/name)
            try:reports[name]=read(COORD/name)
            except Exception as failure:ERRORS.append("Report "+name+": "+str(failure))
    client=reports.get("client-"+PHASE+".json",{});details={c["scenarioId"]:c for c in client.get("captures",[])}
    screenshots=[]
    for p in sorted((ROOT/("run-compatibility-client-"+PHASE)/"screenshots").glob("*.png")):
        record=copy(p,Path("screenshots/nested-restore")/p.name)
        try:
            detail=details[p.stem];provenance(detail)
            require(p.stem in SCENARIOS and digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Capture identity differs")
            data=p.read_bytes();require(data[:8]==b"\x89PNG\r\n\x1a\n" and int.from_bytes(data[16:20],"big")==1280 and int.from_bytes(data[20:24],"big")==720,"Wrong native PNG dimensions")
            require(detail["integratedServer"] is False and detail["guiWidth"]==640 and detail["guiHeight"]==360,"Wrong native client scope")
            if p.stem.endswith("-world"):require(detail["unopenedWorldView"] is True,"Missing real unopened-world target")
            elif p.stem.endswith("-open"):require(detail["nativeChestState"]["screenClass"]=="net.minecraft.client.gui.screens.inventory.ContainerScreen","Missing actual native chest screen")
            else:require(detail["nativeNestedEditorView"]["mode"] in {"entry","preview"},"Missing actual server editor view")
            record.update({"scenarioId":p.stem,"runId":RUN,"sourceCommit":COMMIT,"originalCapture":detail,
                           "scope":"Original native operator restoration or first chest opening over a separate dedicated TCP connection on exact beta.3"});screenshots.append(record)
        except Exception as failure:
            record["scope"]="Original partial diagnostic screenshot, not passing evidence";ERRORS.append("Capture: "+str(failure))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/nested-restore")/p.name)
    for p in sorted(LOWER.rglob("*")):
        if p.is_file():copy(p,Path("inputs/original-public-stack/lower")/p.relative_to(LOWER))
    base=ROOT/"src/compatibility/resources/data"
    for p in sorted(base.rglob("*.json")):copy(p,Path("inputs/original-public-compatibility")/p.relative_to(base))
    fml=ROOT/("run-compatibility-client-"+PHASE)/"config/fml.toml"
    if fml.is_file():copy(fml,Path("inputs/disposable-client-launch/fml.toml"))
    outcomes={k:os.environ.get("RESTORE_"+k.upper()+"_OUTCOME") for k in ("compile","prior","scenario")}
    if not all(x=="success" for x in outcomes.values()):ERRORS.append("Hosted compile, accepted reuse and narrow restore did not all pass")
    try:
        for d in reports.values():provenance(d)
        for key in ("client-"+PHASE+".json","server-"+PHASE+".json","nested-restore-orchestration.json"):require(reports[key]["passed"] is True,"Incomplete "+key)
        require(reports["nested-inputs.json"]==approved_inputs(),"Runtime fixture inputs differ from approved public originals")
        reference=reports["nested-restore-reference.json"];require(reference==approved_reference(),"Reused native baseline or synthetic override differs")
        require(client["complete"] and not client["directServerBridgeUsed"] and not client["viewInjectionUsed"],"Client scope differs")
        require(client["operatorOpenCommands"]==1 and client["directPayloadRequests"]==0 and client["nativeScreenMouseHits"]==12,
                "Restore did not use the intended native search/item/source/preview/Apply path")
        require(client["nativeChestUseCount"]==2 and [x["stage"] for x in client["nativeChestUseInputs"]]==STAGES,"Only two native first opens required")
        for use in client["nativeChestUseInputs"]:
            provenance(use);require(use["renderedHitResultUsed"] and not use["hitResultInjected"] and not use["directMenuOpen"]
                and use["inputPath"]=="KeyMapping.click(options.keyUse.getKey())" and use["distance"]<4.5,"Native use was not ordinary in-reach chest interaction")
        require(client["plannedCaptures"]==SCENARIOS and [c["scenarioId"] for c in client["captures"]]==SCENARIOS and len(screenshots)==6,"Missing original restore frames")
        server=reports["server-"+PHASE+".json"]
        require(server["complete"] and server["fixtureSetups"]==1 and server["fixtureInventoryGrants"]==0
                and server["directLootGenerationCalls"]==0 and server["matchedLootSeed"]==42 and server["editedSource"]==TARGET,"Wrong fixture scope")
        a=server["states"];b=client["chestStates"];require([x["stage"] for x in a]==STAGES==[x["stage"] for x in b],"Native sequence incomplete")
        witnesses=server["unopenedWitnesses"];require(len(witnesses)==4 and [x["stage"] for x in witnesses[:2]]==STAGES==[x["stage"] for x in witnesses[2:]],"Missing initial/pre-open NBT witnesses")
        positions=set()
        for i,w in enumerate(witnesses):
            provenance(w);raw=w["raw"];table=TARGET if w["stage"].endswith("selected") else CONTROL
            require(w["when"]==("initial-setup" if i<2 else "immediately-before-native-open") and raw["lootTable"]==table
                    and raw["lootTableSeed"]==42 and not raw["hasResolvedItems"],"Chest was not fresh with the approved table/seed")
            if i<2:positions.add(tuple(raw["position"]))
            else:require(raw==witnesses[i-2]["raw"],"Unopened chest changed before native first use")
        require(len(positions)==2,"A first-open case reused a container")
        events=server["containerOpenEvents"];require([e["stage"] for e in events]==STAGES,"Missing actual server-open events")
        for e in events:
            provenance(e);require(e["lootTableConsumed"] and e["menuClass"]=="net.minecraft.world.inventory.ChestMenu" and e["eventClass"].endswith("PlayerContainerEvent$Open"),"Wrong server native event")
        caps=[x for x in client["captures"] if x["scenarioId"].endswith("-open")]
        for s,c,cap,e,use,w in zip(a,b,caps,events,client["nativeChestUseInputs"],witnesses[2:]):
            provenance(s);provenance(c);state=s["state"];baseline=reference["baselineSelected" if s["stage"].endswith("selected") else "baselineControl"]
            for key in ("slots","counts","inventorySha256","carried"):
                require(state[key]==c["state"][key]==cap["nativeChestState"][key]==baseline[key],"Server/client/capture differs from accepted baseline")
            for key in ("table","seed","position","slotsSha256","originalLootResourcesSha256","originalRecipeResourcesSha256","loadedRecipeIdsSha256"):
                require(state[key]==baseline[key],"Baseline table, seed, slots, position or unrelated resources changed: "+key)
            require(state["position"]==e["position"]==use["position"]==w["raw"]["position"]==cap["chestPosition"],"Native target differs")
            require(len(state["slots"])==27 and state["lootTableConsumed"] and state["seed"]==42 and state["carried"]=={"item":"minecraft:air","count":0},"Wrong resolved chest state")
            n=state["nestedSourceState"];require(n["source"]==TARGET and n["path"]=="pools/0/entries/0" and n["sourcePack"]=="file/lrm-stack-lower","Wrong nested source scope")
            require(n["loadedEntry"]["type"]=="minecraft:loot_table" and n["loadedEntry"]["value"]==CHILD
                    and n["weight"]==1 and n["quality"]==0 and n["nativeReloadsSinceBaseline"]==1,"Nested reference was not restored by one settled native edit")
            require(state["ruleCount"]==0 and n["rules"]==[],"Restore did not remove exactly the one override")
            for key in ("loadedTableSha256","childLoadedTableSha256","controlLoadedTableSha256","originalNestedSha256"):
                require(n[key]==baseline["nestedSourceState"][key],"Restored parent or unchanged shared child/control differs: "+key)
        initial=server["initialNestedState"];n=initial["nestedSourceState"];old=reference["disabledSelected"]["nestedSourceState"]
        require(initial["ruleCount"]==1 and n["rules"]==reference["initialRules"]["rules"] and n["nativeReloadsSinceBaseline"]==0,"Initial fixture differs from the single accepted disable")
        for key in ("loadedEntry","weight","quality","loadedTableSha256","childLoadedTableSha256","controlLoadedTableSha256","originalNestedSha256","sourcePack"):
            require(n[key]==old[key],"Initial server did not load the accepted disabled state: "+key)
        before=details[SCENARIOS[0]]["nativeNestedEditorView"];preview=details[SCENARIOS[1]]["nativeNestedEditorView"];after=details[SCENARIOS[2]]["nativeNestedEditorView"]
        require(before["mode"]==after["mode"]=="entry" and preview["mode"]=="preview" and before["weightInput"]["value"]==0 and after["weightInput"]["value"]==1,"Native editor before/after values differ")
        require("disabled by manager" in json.dumps(before) and "original datapack behavior" in json.dumps(after)
                and "restore loot_table "+TARGET+" pools/0/entries/0" in preview["lines"]
                and "Whole nested reference: every child output is affected at this source" in json.dumps(preview),"Native restore scope is missing")
        entries={key:json.loads(next(x[len(key):] for x in preview["lines"] if x.startswith(key))) for key in ("Before entry: ","After entry: ")}
        require(entries["Before entry: "]["weight"]==0 and entries["After entry: "].get("weight",1)==1
                and all(v["type"]=="minecraft:loot_table" and v["value"]==CHILD for v in entries.values()),"Native preview does not restore the same child reference")
        require(before["version"]==preview["version"]==initial["serverRevision"] and after["version"]==a[0]["state"]["serverRevision"]==a[1]["state"]["serverRevision"]
                and after["version"]>before["version"],"Editor revisions differ from settled server states")
        identities=[reports["identity-server-"+PHASE+".json"],reports["identity-addon-client-"+PHASE+".json"]]
        for d in identities:
            require(d["status"]=="passed" and d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Runtime target differs")
            require(d["productionJar"]=={"file":JAR_NAME,"bytes":JAR_BYTES,"sha256":JAR_SHA},"Runtime did not load exact accepted package")
            require(all(x["codeSourceMatchesJar"] and x["resourceBytesMatchJar"] for x in d["classOrigins"]),"Archive origin proof failed")
        require(identities[0]["processSession"]!=identities[1]["processSession"],"Client/server were not separate processes")
        require(reports["server-stopped-"+PHASE+".json"]["normalServerStoppedEvent"] is True,"Fixture shutdown missing")
        o=reports["nested-restore-orchestration.json"]
        require(len(o["processes"])==2 and all(not o[k] for k in ("previousPassingCasesRerun","restartChecksRepeated","disableMatrixRepeated","recipeChecksRepeated","compactScreenshotsRepeated","backupRollbackChecksRepeated")),"Passing cases were repeated")
        require(o["syntheticRuleRecreatedBeforeFirstLaunch"] and o["initialRulesSha256"]==hashlib.sha256((json.dumps(reference["initialRules"],indent=2)+"\n").encode()).hexdigest()
                and o["referenceSha256"]==digest(COORD/"nested-restore-reference.json"),"Synthetic initialization provenance differs")
        require(tomllib.loads(fml.read_text())["earlyWindowControl"] is False and o["renderedClientLaunchWorkaround"]["reusedFromRun"]==PRIOR_RUN,"Disposable launch setting differs from declared scope")
    except Exception as failure:ERRORS.append("Native restore validation: "+str(failure))
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-nested-restore-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,"candidateJars":candidates,"stepOutcomes":outcomes,
              "newNativeNestedRestoreChecksPassed":not ERRORS,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"reusedAcceptedEvidence":reused,"files":FILES,
              "limitations":["One existing whole nested-table reference restored through native search/navigation/Preview restore original/Apply; no new feature or child-table edit",
              "Only the accepted public synthetic disable rule is recreated before first launch; this is not an imported old world or a new persistence/restart test",
              "Two distinct first-open single chests at fixed seed 42, zero luck and approved eligible tables match all 27 reused baseline slots; no sampling or probability estimate",
              "Prior disable, restart, backup rollback, recipe, compact and precedence evidence is reused unchanged with its actual candidate/run scope",
              "Disposable-client earlyWindowControl=false is reused; default early-window startup and private/full-pack parity remain outside scope",
              "Six new originals prove only this native restore/chest path; earlier headless checks have logs/results and no screenshot, and old demos retain their actual scope"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Native nested-reference restoration evidence","",f"Run: {manifest['runUrl']}",f"Tested commit: {COMMIT}",
           f"New native restore checks passed: {manifest['newNativeNestedRestoreChecksPassed']}",f"Exact candidate: {JAR_NAME}; {JAR_BYTES} bytes; SHA-256 {JAR_SHA}","",
           "The ordinary operator restores the existing parent override, then opens one fresh selected chest and one unrelated control over TCP.",
           "Passing requires all 27 slots to match the reused native baseline (three diamonds selected, one diamond control), with unchanged loaded shared-child/control tables and unrelated recipes.",
           "Original captures and scoped reports are below; no raw player/world files, secrets or external assets are collected.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {c['scenarioId']} | {c['path']} | {c['sha256']} |" for c in screenshots]
    lines += ["","## Scope",""]+["- "+s for s in manifest["limitations"]]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in sorted(OUT.rglob("*")) if p.is_file()))
    print(json.dumps({"newNativeNestedRestoreChecksPassed":not ERRORS,"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Native restore evidence validation failed")

if __name__=="__main__":main()
