#!/usr/bin/env python3
"""Reconcile native nested-reference edits, first-open contents and original captures."""
from __future__ import annotations
import json
import os
from pathlib import Path
import shutil
import tomllib
from run_nested_chests import ROOT,COORD,PRIOR,PRIOR_RUN,LOWER,PHASE,JAR_NAME,JAR_SHA,JAR_BYTES,digest,read,require,validate_prior,approved_inputs

OUT=ROOT/"nested-chest-evidence"
RUN=os.environ.get("GITHUB_RUN_ID","unknown");COMMIT=os.environ.get("GITHUB_SHA","unknown")
FILES=[];ERRORS=[]
TARGET="loot_recipe_manager_compat:stack_nested";CHILD="loot_recipe_manager_compat:selected";CONTROL="loot_recipe_manager_compat:unrelated"
STAGES=["baseline-selected","baseline-control","disabled-selected","disabled-control"]
SCENARIOS=["00-baseline-selected-open","01-baseline-control-open","02-nested-reference-entry","03-nested-disable-preview",
           "04-nested-source-disabled","05-disabled-unopened-world","06-disabled-selected-open","07-disabled-control-open"]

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
    names=["nested-chests-orchestration.json","nested-inputs.json"]+[x+PHASE+".json" for x in
           ("server-ready-","server-","server-stopped-","client-","identity-server-","identity-addon-client-")]
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/nested-chests")/name)
            try:reports[name]=read(COORD/name)
            except Exception as failure:ERRORS.append("Report "+name+": "+str(failure))
    client=reports.get("client-"+PHASE+".json",{});details={c["scenarioId"]:c for c in client.get("captures",[])}
    screenshots=[]
    for p in sorted((ROOT/("run-compatibility-client-"+PHASE)/"screenshots").glob("*.png")):
        record=copy(p,Path("screenshots/nested-chests")/p.name)
        try:
            detail=details[p.stem];provenance(detail)
            require(p.stem in SCENARIOS and digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Capture identity differs")
            data=p.read_bytes();require(data[:8]==b"\x89PNG\r\n\x1a\n" and int.from_bytes(data[16:20],"big")==1280 and int.from_bytes(data[20:24],"big")==720,"Wrong native PNG dimensions")
            require(detail["integratedServer"] is False and detail["guiWidth"]==640 and detail["guiHeight"]==360,"Wrong native client scope")
            if p.stem.endswith("-world"):require(detail["unopenedWorldView"] is True,"Missing real unopened-world target")
            elif p.stem.endswith("-open"):require(detail["nativeChestState"]["screenClass"]=="net.minecraft.client.gui.screens.inventory.ContainerScreen","Missing actual native chest screen")
            else:require(detail["nativeNestedEditorView"]["mode"] in {"entry","preview"},"Missing actual server editor view")
            record.update({"scenarioId":p.stem,"runId":RUN,"sourceCommit":COMMIT,"originalCapture":detail,
                           "scope":"Original native operator edit or first chest opening over a separate dedicated TCP connection on exact beta.3"});screenshots.append(record)
        except Exception as failure:
            record["scope"]="Original partial diagnostic screenshot, not passing evidence";ERRORS.append("Capture: "+str(failure))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/nested-chests")/p.name)
    for p in sorted(LOWER.rglob("*")):
        if p.is_file():copy(p,Path("inputs/original-public-stack/lower")/p.relative_to(LOWER))
    base=ROOT/"src/compatibility/resources/data"
    for p in sorted(base.rglob("*.json")):copy(p,Path("inputs/original-public-compatibility")/p.relative_to(base))
    fml=ROOT/("run-compatibility-client-"+PHASE)/"config/fml.toml"
    if fml.is_file():copy(fml,Path("inputs/disposable-client-launch/fml.toml"))
    outcomes={k:os.environ.get("NESTED_"+k.upper()+"_OUTCOME") for k in ("compile","prior","scenario")}
    if not all(x=="success" for x in outcomes.values()):ERRORS.append("Hosted compile, accepted reuse and nested scenario did not all pass")
    try:
        for d in reports.values():provenance(d)
        for key in ("client-"+PHASE+".json","server-"+PHASE+".json","nested-chests-orchestration.json"):require(reports[key]["passed"] is True,"Incomplete "+key)
        require(reports["nested-inputs.json"]==approved_inputs(),"Runtime fixture inputs differ from approved public originals")
        require(client["complete"] and not client["directServerBridgeUsed"] and not client["viewInjectionUsed"],"Client scope differs")
        require(client["operatorOpenCommands"]==1 and client["directPayloadRequests"]==0 and client["nativeScreenMouseHits"]==12,
                "Edit did not use the intended native search/item/source/preview/Apply path")
        require(client["nativeChestUseCount"]==4 and [x["stage"] for x in client["nativeChestUseInputs"]]==STAGES,"Exactly four native first opens required")
        for use in client["nativeChestUseInputs"]:
            provenance(use);require(use["renderedHitResultUsed"] and not use["hitResultInjected"] and not use["directMenuOpen"]
                and use["inputPath"]=="KeyMapping.click(options.keyUse.getKey())" and use["distance"]<4.5,"Native use was not ordinary in-reach chest interaction")
        require(client["plannedCaptures"]==SCENARIOS and [c["scenarioId"] for c in client["captures"]]==SCENARIOS and len(screenshots)==8,"Missing original nested-case frames")
        server=reports["server-"+PHASE+".json"]
        require(server["complete"] and server["fixtureSetups"]==1 and server["fixtureInventoryGrants"]==0
                and server["directLootGenerationCalls"]==0 and server["matchedLootSeed"]==42 and server["editedSource"]==TARGET,"Wrong fixture scope")
        a=server["states"];b=client["chestStates"];require([x["stage"] for x in a]==STAGES==[x["stage"] for x in b],"Native sequence incomplete")
        witnesses=server["unopenedWitnesses"];require(len(witnesses)==8 and [x["stage"] for x in witnesses[:4]]==STAGES==[x["stage"] for x in witnesses[4:]],"Missing initial/pre-open NBT witnesses")
        positions=set()
        for i,w in enumerate(witnesses):
            provenance(w);raw=w["raw"];table=TARGET if w["stage"].endswith("selected") else CONTROL
            require(w["when"]==("initial-setup" if i<4 else "immediately-before-native-open") and raw["lootTable"]==table
                    and raw["lootTableSeed"]==42 and not raw["hasResolvedItems"],"Chest was not fresh with the approved table/seed")
            if i<4:positions.add(tuple(raw["position"]))
            else:require(raw==witnesses[i-4]["raw"],"Unopened chest changed before native first use")
        require(len(positions)==4,"A first-open case reused a container")
        events=server["containerOpenEvents"];require([e["stage"] for e in events]==STAGES,"Missing real native server-open events")
        for e in events:
            provenance(e);require(e["lootTableConsumed"] and e["menuClass"]=="net.minecraft.world.inventory.ChestMenu" and e["eventClass"].endswith("PlayerContainerEvent$Open"),"Wrong server native event")
        caps=[x for x in client["captures"] if x["scenarioId"].endswith("-open")]
        for s,c,cap,e,use,w in zip(a,b,caps,events,client["nativeChestUseInputs"],witnesses[4:]):
            provenance(s);provenance(c);state=s["state"];disabled=s["stage"].startswith("disabled")
            for key in ("slots","counts","inventorySha256","carried"):require(state[key]==c["state"][key]==cap["nativeChestState"][key],"Server/client/capture chest state differs")
            require(state["position"]==e["position"]==use["position"]==w["raw"]["position"]==cap["chestPosition"],"Native target differs")
            require(len(state["slots"])==27 and state["lootTableConsumed"] and state["seed"]==42 and state["carried"]=={"item":"minecraft:air","count":0},"Wrong resolved chest state")
            n=state["nestedSourceState"];require(n["source"]==TARGET and n["path"]=="pools/0/entries/0" and n["sourcePack"]=="file/lrm-stack-lower","Wrong nested source scope")
            require(n["loadedEntry"]["type"]=="minecraft:loot_table" and n["loadedEntry"]["value"]==CHILD
                    and n["weight"]==(0 if disabled else 1) and n["quality"]==0 and n["nativeReloadsSinceBaseline"]==int(disabled),"Loaded nested reference does not reflect one settled native edit")
            require(state["ruleCount"]==int(disabled) and len(n["rules"])==int(disabled),"Unexpected extra override")
            if disabled:
                rule=n["rules"][0];require(rule["domain"]=="loot_table" and rule["source"]==TARGET and rule["path"]==n["path"]
                    and rule["action"]=="disable" and rule["baselineHash"]==n["originalNestedSha256"],"Rule changed the child or another source")
        states={x["stage"]:x["state"] for x in a}
        require(sum(states["baseline-selected"]["counts"].values())==3,"Nested baseline is not an eligible positive control")
        require(states["disabled-selected"]["counts"]=={"minecraft:diamond":0,"minecraft:emerald":0}
                and all(s=={"item":"minecraft:air","count":0} for s in states["disabled-selected"]["slots"]),"Disabled nested reference still delivered items")
        for stage in ("baseline-control","disabled-control"):
            require(states[stage]["counts"]=={"minecraft:diamond":1,"minecraft:emerald":0} and states[stage]["slots"]==states["baseline-control"]["slots"],"Independent control changed")
        for key in ("inventorySha256","originalLootResourcesSha256","originalRecipeResourcesSha256","loadedRecipeIdsSha256"):
            require(len({x["state"][key] for x in a})==1,"Unrelated resources/recipes or player inventory changed")
        for key in ("childLoadedTableSha256","controlLoadedTableSha256","originalNestedSha256"):
            require(len({x["state"]["nestedSourceState"][key] for x in a})==1,"Nested source or independent loaded table changed unexpectedly")
        require(states["baseline-selected"]["nestedSourceState"]["loadedTableSha256"]!=states["disabled-selected"]["nestedSourceState"]["loadedTableSha256"],"Nested runtime table did not change")
        before=details[SCENARIOS[2]]["nativeNestedEditorView"];preview=details[SCENARIOS[3]]["nativeNestedEditorView"];after=details[SCENARIOS[4]]["nativeNestedEditorView"]
        require(before["mode"]==after["mode"]=="entry" and preview["mode"]=="preview" and before["weightInput"]["value"]==1 and after["weightInput"]["value"]==0,"Native editor before/after values differ")
        require("Scope: this whole nested-table reference" in json.dumps(before) and "Whole nested reference: every child output is affected at this source" in json.dumps(preview)
                and "Before entry:" in json.dumps(preview) and "After entry:" in json.dumps(preview) and "disabled by manager" in json.dumps(after),"Native scope/preview/state is missing")
        require(before["version"]==preview["version"]==states["baseline-control"]["serverRevision"] and after["version"]==states["disabled-selected"]["serverRevision"],"Editor revision differs from actual settled server state")
        identities=[reports["identity-server-"+PHASE+".json"],reports["identity-addon-client-"+PHASE+".json"]]
        for d in identities:
            require(d["status"]=="passed" and d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Runtime target differs")
            require(d["productionJar"]=={"file":JAR_NAME,"bytes":JAR_BYTES,"sha256":JAR_SHA},"Runtime did not load exact accepted package")
            require(all(x["codeSourceMatchesJar"] and x["resourceBytesMatchJar"] for x in d["classOrigins"]),"Archive origin proof failed")
        require(identities[0]["processSession"]!=identities[1]["processSession"],"Client/server were not separate processes")
        require(reports["server-stopped-"+PHASE+".json"]["normalServerStoppedEvent"] is True,"Fixture shutdown missing")
        o=reports["nested-chests-orchestration.json"]
        require(len(o["processes"])==2 and all(not o[k] for k in ("previousPassingCasesRerun","restartChecksRepeated","rollbackChecksRepeated","recipeChecksRepeated","compactScreenshotsRepeated")),"Passing cases were repeated")
        require(tomllib.loads(fml.read_text())["earlyWindowControl"] is False and o["renderedClientLaunchWorkaround"]["reusedFromRun"]==PRIOR_RUN,"Disposable launch setting differs from declared scope")
    except Exception as failure:ERRORS.append("Native nested validation: "+str(failure))
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-nested-chest-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,"candidateJars":candidates,"stepOutcomes":outcomes,
              "newNativeNestedChecksPassed":not ERRORS,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"reusedAcceptedEvidence":reused,"files":FILES,
              "limitations":["One existing whole nested-table reference disabled through native operator search/navigation/preview/Apply; no per-item child exclusion or private/full-pack parity",
              "Four distinct fresh single chests at fixed seed 42, zero luck and existing eligible tables; no sampling, seed search or probability estimate",
              "No restart/persistence, rollback, recipe, compact, precedence matrix or older direct-entry matrix repeated; their accepted originals are reused unchanged",
              "The existing approved disposable-client earlyWindowControl=false setting is reused; default early-window startup is outside this gameplay result",
              "Eight originals depict this native edit/chest case only; previous headless checks have logs/results and no screenshot; old demos and beta.2 keep actual scope"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Native nested-reference chest evidence","",f"Run: {manifest['runUrl']}",f"Tested commit: {COMMIT}",
           f"New native nested checks passed: {manifest['newNativeNestedChecksPassed']}",f"Exact candidate: {JAR_NAME}; {JAR_BYTES} bytes; SHA-256 {JAR_SHA}","",
           "Original native search/item/source navigation and reviewed parent-reference disable, followed by actual fresh chest opening over TCP.",
           "The child table, independent control, original resources, recipe IDs and empty inventory are checked. No player/world files, secrets or external assets are collected.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {c['scenarioId']} | {c['path']} | {c['sha256']} |" for c in screenshots]
    lines += ["","## Scope",""]+["- "+s for s in manifest["limitations"]]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in sorted(OUT.rglob("*")) if p.is_file()))
    print(json.dumps({"newNativeNestedChecksPassed":not ERRORS,"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Native nested evidence validation failed")

if __name__=="__main__":main()
