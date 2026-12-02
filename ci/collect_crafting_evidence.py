#!/usr/bin/env python3
"""Collect original crafting frames and actual server results, with scoped prior evidence."""
from __future__ import annotations
import json
import os
from pathlib import Path
import shutil
from run_native_crafting import ROOT,COORD,PRIOR,PRIOR_RUN,JAR_NAME,JAR_SHA,JAR_BYTES,digest,read,require,validate_prior

OUT=ROOT/"crafting-evidence"
RUN=os.environ.get("GITHUB_RUN_ID","unknown")
COMMIT=os.environ.get("GITHUB_SHA","unknown")
FILES=[];ERRORS=[]
SCENARIOS=["00-baseline-selected-grid","01-baseline-selected-taken","02-baseline-control-grid",
           "03-disabled-selected-grid","04-disabled-selected-click","05-disabled-control-grid",
           "06-restored-selected-grid","07-restored-selected-taken","08-restored-control-grid"]
STAGES=["baseline-selected-grid","baseline-selected-taken","baseline-control-grid","baseline-control-taken",
        "recipe-disabled","disabled-selected-grid","disabled-selected-click","disabled-selected-returned",
        "disabled-control-grid","disabled-control-taken","recipe-restored","restored-selected-grid",
        "restored-selected-taken","restored-control-grid","restored-control-taken"]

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
        reused=validate_prior(OUT/candidates[0]["path"])
        prefix=Path("prior-green")/(PRIOR_RUN+"-attempt-1")
        for p in sorted(PRIOR.rglob("*")):
            if p.is_file():copy(p,prefix/p.relative_to(PRIOR))
        reused["artifactPath"]=prefix.as_posix()
    except Exception as failure:ERRORS.append("Prior evidence: "+str(failure))
    reports={}
    names=["crafting-orchestration.json","server-ready-crafting.json","server-crafting.json","server-stopped-crafting.json",
           "client-crafting.json","identity-server-crafting.json","identity-addon-client-crafting.json"]
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/crafting")/name)
            try:reports[name]=read(COORD/name)
            except Exception as failure:ERRORS.append("Report "+name+": "+str(failure))
    client=reports.get("client-crafting.json",{});details={c["scenarioId"]:c for c in client.get("captures",[])}
    screenshots=[]
    for p in sorted((ROOT/"run-compatibility-client-crafting/screenshots").glob("*.png")):
        record=copy(p,Path("screenshots/crafting")/p.name)
        try:
            detail=details[p.stem];provenance(detail)
            require(p.stem in SCENARIOS and digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Capture identity differs")
            data=p.read_bytes();require(data[:8]==b"\x89PNG\r\n\x1a\n" and int.from_bytes(data[16:20],"big")==1280 and int.from_bytes(data[20:24],"big")==720,"Wrong native PNG dimensions")
            require(detail["integratedServer"] is False and detail["guiWidth"]==640 and detail["guiHeight"]==360,"Wrong native client scope")
            require("nativeCraftingState" in detail,"Missing actual native inventory observation")
            record.update({"scenarioId":p.stem,"runId":RUN,"sourceCommit":COMMIT,"originalCapture":detail,
                           "scope":"Original native vanilla Survival inventory on an actual dedicated connection; exact packaged beta.3"});screenshots.append(record)
        except Exception as failure:
            record["scope"]="Original partial diagnostic screenshot, not passing evidence";ERRORS.append("Capture: "+str(failure))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/crafting")/p.name)
    inputs=ROOT/"src/compatibility/resources/data"
    for p in sorted(inputs.rglob("*.json")):copy(p,Path("inputs/original-public-compatibility")/p.relative_to(inputs))
    outcomes={k:os.environ.get("CRAFT_"+k.upper()+"_OUTCOME") for k in ("compile","prior","scenario")}
    if not all(x=="success" for x in outcomes.values()):ERRORS.append("Hosted compile, prior reuse and native scenario did not all pass")
    try:
        for d in reports.values():provenance(d)
        for key in ("client-crafting.json","server-crafting.json","crafting-orchestration.json"):require(reports[key]["passed"] is True,"Incomplete "+key)
        require(client["complete"] and client["directServerBridgeUsed"] is False and client["viewInjectionUsed"] is False,"Client scope differs")
        require(client["nativeContainerMouseHits"]>=28 and len(client["nativeContainerClicks"])==client["nativeContainerMouseHits"],"Native inventory clicks incomplete")
        require(all(x["accepted"] and x["screenClass"]=="net.minecraft.client.gui.screens.inventory.InventoryScreen" for x in client["nativeContainerClicks"]),"Non-native inventory action")
        require(client["plannedCaptures"]==SCENARIOS and [c["scenarioId"] for c in client["captures"]]==SCENARIOS and len(screenshots)==9,"Missing original crafting frames")
        server=reports["server-crafting.json"]
        require(server["complete"] and server["fixtureInventorySetups"]==1,"Wrong fixture setup count")
        a=server["states"];b=client["craftingStates"]
        require([x["stage"] for x in a]==STAGES==[x["stage"] for x in b],"Native sequence is incomplete")
        for s,c in zip(a,b):
            provenance(s);provenance(c)
            for key in ("ownedCounts","grid","carried","result","inventorySha256","recipeLoaded","otherRecipeIdsSha256"):
                require(s["state"][key]==c["state"][key],"Server/client inventory disagreement at "+s["stage"]+" "+key)
        states={x["stage"]:x["state"] for x in a}
        for key in ("otherRecipeIdsSha256","originalRecipeResourcesSha256","controlRecipe","controlRecipeOriginalHash"):
            require(len({x["state"][key] for x in a})==1,"Unrelated recipe source changed")
        require(states["baseline-selected-taken"]["ownedCounts"]=={"minecraft:echo_shard":1,"minecraft:iron_ingot":3,"minecraft:diamond":1,"minecraft:iron_nugget":0},"Initial native crafting output differs")
        require(states["disabled-selected-click"]["ownedCounts"]==states["disabled-selected-grid"]["ownedCounts"]
                and states["disabled-selected-click"]["result"]=={"item":"minecraft:air","count":0}
                and states["disabled-selected-click"]["craftEvents"]==2,"Disabled native click produced or consumed an item")
        require(states["restored-control-taken"]["ownedCounts"]=={"minecraft:echo_shard":0,"minecraft:iron_ingot":0,"minecraft:diamond":2,"minecraft:iron_nugget":27},"Final ingredient/output accounting differs")
        require([x["output"] for x in server["craftingEvents"]]==[{"item":"minecraft:diamond","count":1},{"item":"minecraft:iron_nugget","count":9},{"item":"minecraft:iron_nugget","count":9},{"item":"minecraft:diamond","count":1},{"item":"minecraft:iron_nugget","count":9}],"Actual server crafting events differ")
        for stage,prior in (("recipe-disabled","baseline-control-taken"),("recipe-restored","disabled-control-taken")):
            require(states[stage]["inventorySha256"]==states[prior]["inventorySha256"],"Manager edit itself altered inventory")
        require(states["recipe-disabled"]["ruleCount"]==1 and not states["recipe-disabled"]["recipeLoaded"]
                and states["recipe-restored"]["ruleCount"]==0 and states["recipe-restored"]["recipeLoaded"],"Authoritative recipe transition differs")
        identities=[reports["identity-server-crafting.json"],reports["identity-addon-client-crafting.json"]]
        for d in identities:
            require(d["status"]=="passed" and d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Runtime target differs")
            require(d["productionJar"]=={"file":JAR_NAME,"bytes":JAR_BYTES,"sha256":JAR_SHA},"Runtime did not load exact accepted package")
            require(all(x["codeSourceMatchesJar"] and x["resourceBytesMatchJar"] for x in d["classOrigins"]),"Archive origin proof failed")
        require(identities[0]["processSession"]!=identities[1]["processSession"],"Client and server were not separate processes")
        require(reports["server-stopped-crafting.json"]["normalServerStoppedEvent"] is True,"Normal server stop missing")
        orchestration=reports["crafting-orchestration.json"]
        require(orchestration["previousPassingCasesRerun"] is False and orchestration["compactScreenshotsRepeated"] is False,"Passing checks were repeated")
    except Exception as failure:ERRORS.append("Native result validation: "+str(failure))
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-crafting-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,
              "candidateJars":candidates,"stepOutcomes":outcomes,"newCraftingChecksPassed":not ERRORS,"validationErrors":ERRORS,
              "newOriginalScreenshots":screenshots,"reusedPanelEvidence":reused,"files":FILES,
              "limitations":["Only original synthetic vanilla-item recipes in a disposable fixture; no private Unyielding, Jail or Storage inputs",
                             "Existing normal/compact images are copied unchanged with their original run identities, not recaptured",
                             "Earlier beta.2 matrices retain beta.2 identity; headless checks have logs/results and no screenshot",
                             "Fixture setup intentionally supplies two echo shards and three iron ingots once; manager edits themselves must not change inventory"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Native recipe application evidence","",f"Run: {manifest['runUrl']}",f"Tested commit: {COMMIT}","",f"New native crafting passed: {manifest['newCraftingChecksPassed']}",
           f"Exact beta.3 JAR: {JAR_NAME}; {JAR_BYTES} bytes; SHA-256 {JAR_SHA}","",
           "Nine original native Survival inventory captures; real TCP clicks and dedicated-server result/ingredient/crafting-event witnesses.",
           "One named bundle retains the complete accepted panel evidence unchanged. No world, player files, credentials or external assets are collected.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {c['scenarioId']} | {c['path']} | {c['sha256']} |" for c in screenshots]
    lines += ["","## Scope",""]+["- "+s for s in manifest["limitations"]]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in sorted(OUT.rglob("*")) if p.is_file()))
    print(json.dumps({"newCraftingChecksPassed":not ERRORS,"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Native crafting evidence validation failed")

if __name__=="__main__":main()
