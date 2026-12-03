#!/usr/bin/env python3
"""Original native first-open evidence, plus accepted prior bundles without recapture."""
from __future__ import annotations
import json
import os
from pathlib import Path
import shutil
from run_native_chests import ROOT,COORD,PRIOR,PRIOR_RUN,JAR_NAME,JAR_SHA,JAR_BYTES,digest,read,require,validate_prior

OUT=ROOT/"chest-evidence"
RUN=os.environ.get("GITHUB_RUN_ID","unknown")
COMMIT=os.environ.get("GITHUB_SHA","unknown")
FILES=[];ERRORS=[]
STAGES=[f"{phase}-{source}" for phase in ("baseline","disabled","restored") for source in ("selected","control")]
SCENARIOS=[f"{i*3+j:02d}-{phase}-{suffix}" for i,phase in enumerate(("baseline","disabled","restored"))
           for j,suffix in enumerate(("unopened-world","selected-open","control-open"))]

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
    names=["chests-orchestration.json","server-ready-chests.json","server-chests.json","server-stopped-chests.json",
           "client-chests.json","identity-server-chests.json","identity-addon-client-chests.json"]
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/chests")/name)
            try:reports[name]=read(COORD/name)
            except Exception as failure:ERRORS.append("Report "+name+": "+str(failure))
    client=reports.get("client-chests.json",{});details={c["scenarioId"]:c for c in client.get("captures",[])}
    screenshots=[]
    for p in sorted((ROOT/"run-compatibility-client-chests/screenshots").glob("*.png")):
        record=copy(p,Path("screenshots/chests")/p.name)
        try:
            detail=details[p.stem];provenance(detail)
            require(p.stem in SCENARIOS and digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Capture identity differs")
            data=p.read_bytes();require(data[:8]==b"\x89PNG\r\n\x1a\n" and int.from_bytes(data[16:20],"big")==1280 and int.from_bytes(data[20:24],"big")==720,"Wrong native PNG dimensions")
            require(detail["integratedServer"] is False and detail["guiWidth"]==640 and detail["guiHeight"]==360,"Wrong native client scope")
            if p.stem.endswith("-world"):require(detail["unopenedWorldView"] is True,"Missing original unopened world view")
            else:require(detail["nativeChestState"]["screenClass"]=="net.minecraft.client.gui.screens.inventory.ContainerScreen","Missing actual native chest screen")
            record.update({"scenarioId":p.stem,"runId":RUN,"sourceCommit":COMMIT,"originalCapture":detail,
                           "scope":"Original world/native single-chest screen on an actual dedicated TCP connection; exact packaged beta.3"});screenshots.append(record)
        except Exception as failure:
            record["scope"]="Original partial diagnostic screenshot, not passing evidence";ERRORS.append("Capture: "+str(failure))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/chests")/p.name)
    inputs=ROOT/"src/compatibility/resources/data"
    for p in sorted(inputs.rglob("*.json")):copy(p,Path("inputs/original-public-compatibility")/p.relative_to(inputs))
    outcomes={k:os.environ.get("CHEST_"+k.upper()+"_OUTCOME") for k in ("compile","prior","scenario")}
    if not all(x=="success" for x in outcomes.values()):ERRORS.append("Hosted compile, prior reuse and native scenario did not all pass")
    try:
        for d in reports.values():provenance(d)
        for key in ("client-chests.json","server-chests.json","chests-orchestration.json"):require(reports[key]["passed"] is True,"Incomplete "+key)
        require(client["complete"] and client["directServerBridgeUsed"] is False and client["viewInjectionUsed"] is False,"Client scope differs")
        require(client["nativeChestUseCount"]==6 and [x["stage"] for x in client["nativeChestUseInputs"]]==STAGES,"Exactly six native use inputs required")
        for use in client["nativeChestUseInputs"]:
            provenance(use)
            require(use["renderedHitResultUsed"] and not use["hitResultInjected"] and not use["directMenuOpen"]
                    and use["inputPath"]=="KeyMapping.click(options.keyUse.getKey())" and use["distance"]<4.5,"Native use was not an ordinary rendered in-reach interaction")
        require(client["plannedCaptures"]==SCENARIOS and [c["scenarioId"] for c in client["captures"]]==SCENARIOS and len(screenshots)==9,"Missing original chest frames")
        server=reports["server-chests.json"]
        require(server["complete"] and server["fixtureSetups"]==1 and server["fixtureInventoryGrants"]==0
                and server["directLootGenerationCalls"]==0 and server["matchedLootSeed"]==42,"Wrong fixture scope")
        a=server["states"];b=client["chestStates"]
        require([x["stage"] for x in a]==STAGES==[x["stage"] for x in b],"Native sequence incomplete")
        witnesses=server["unopenedWitnesses"]
        require(len(witnesses)==12 and [x["stage"] for x in witnesses[:6]]==STAGES==[x["stage"] for x in witnesses[6:]],"Missing initial/pre-open raw NBT witnesses")
        positions=set()
        for i,w in enumerate(witnesses):
            provenance(w);raw=w["raw"]
            source="selected" if w["stage"].endswith("selected") else "unrelated"
            require(w["when"]==("initial-setup" if i<6 else "immediately-before-native-open")
                    and raw["lootTable"]=="loot_recipe_manager_compat:"+source and raw["lootTableSeed"]==42 and not raw["hasResolvedItems"],"Chest was not fresh/unopened with matched table and seed")
            if i<6:positions.add(tuple(raw["position"]))
            else:require(raw==witnesses[i-6]["raw"],"Unopened chest changed before its first native open")
        require(len(positions)==6,"Fresh cases reused a container position")
        events=server["containerOpenEvents"]
        require([e["stage"] for e in events]==STAGES,"Missing real server native container-open event")
        for e in events:
            provenance(e);require(e["lootTableConsumed"] and e["menuClass"]=="net.minecraft.world.inventory.ChestMenu"
                                 and e["eventClass"].endswith("PlayerContainerEvent$Open"),"Unexpected server native open witness")
        for s,c,cap,event,use,w in zip(a,b,[x for x in client["captures"] if x["scenarioId"].endswith("-open")],events,client["nativeChestUseInputs"],witnesses[6:]):
            provenance(s);provenance(c)
            for key in ("slots","counts","inventorySha256","carried"):
                require(s["state"][key]==c["state"][key]==cap["nativeChestState"][key],"Server/client/rendered chest disagreement at "+s["stage"]+" "+key)
            require(s["state"]["position"]==event["position"]==use["position"]==w["raw"]["position"]==cap["chestPosition"],"Native opening target differs")
            require(s["state"]["lootTableConsumed"] and s["state"]["seed"]==42 and c["state"]["carried"]=={"item":"minecraft:air","count":0},"Wrong resolved chest state")
            require(s["state"]["ruleCount"]==(1 if s["stage"].startswith("disabled") else 0),"Unexpected override count")
        states={x["stage"]:x["state"] for x in a}
        require(states["baseline-selected"]["counts"]["minecraft:diamond"]>0,"Missing positive selected-source control")
        require(states["disabled-selected"]["counts"]=={"minecraft:diamond":0,"minecraft:emerald":3},"Disabled source still generated in a fresh chest")
        require(states["baseline-selected"]["slots"]==states["restored-selected"]["slots"],"Rollback did not reproduce exact matched chest slots")
        for stage in ("baseline-control","disabled-control","restored-control"):
            require(states[stage]["counts"]=={"minecraft:diamond":1,"minecraft:emerald":0}
                    and states[stage]["slots"]==states["baseline-control"]["slots"],"Unaffected control changed")
        for key in ("inventorySha256","originalLootResourcesSha256","originalRecipeResourcesSha256","loadedRecipeIdsSha256"):
            require(len({s["state"][key] for s in a})==1,"Unrelated sources or player inventory changed")
        identities=[reports["identity-server-chests.json"],reports["identity-addon-client-chests.json"]]
        for d in identities:
            require(d["status"]=="passed" and d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Runtime target differs")
            require(d["productionJar"]=={"file":JAR_NAME,"bytes":JAR_BYTES,"sha256":JAR_SHA},"Runtime did not load exact accepted package")
            require(all(x["codeSourceMatchesJar"] and x["resourceBytesMatchJar"] for x in d["classOrigins"]),"Archive origin proof failed")
        require(identities[0]["processSession"]!=identities[1]["processSession"],"Client and server were not separate processes")
        require(reports["server-stopped-chests.json"]["normalServerStoppedEvent"] is True,"Normal server stop missing")
        orchestration=reports["chests-orchestration.json"]
        require(not orchestration["previousPassingCasesRerun"] and not orchestration["compactScreenshotsRepeated"] and not orchestration["recipeChecksRepeated"],"Passing checks were repeated")
    except Exception as failure:ERRORS.append("Native result validation: "+str(failure))
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-chest-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,
              "candidateJars":candidates,"stepOutcomes":outcomes,"newNativeChestChecksPassed":not ERRORS,"validationErrors":ERRORS,
              "newOriginalScreenshots":screenshots,"reusedCraftingEvidence":reused,"files":FILES,
              "limitations":["One already-approved synthetic selected table and its existing unaffected control; no private pack inputs or full-pack parity",
                             "Six fresh distinct single chests, fixed seed 42, zero player luck, no conditional/function/position dependencies in these approved tables; no seed search or probability estimate",
                             "Only fixture placement/positioning is scripted; the rendered block target and normal use key open the actual chest; no direct fill, generation call, menu opening or item transfer",
                             "Recipe and compact cases were reused unchanged, not rerun; previous headless checks retain their own logs/results and have no screenshot",
                             "Earlier beta.2 matrices retain their original JAR/run scope; previous failed parent runs are not relabeled successful"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Native fresh chest-opening evidence","",f"Run: {manifest['runUrl']}",f"Tested commit: {COMMIT}","",f"New native chest checks passed: {manifest['newNativeChestChecksPassed']}",
           f"Exact beta.3 JAR: {JAR_NAME}; {JAR_BYTES} bytes; SHA-256 {JAR_SHA}","",
           "Nine original native captures: three closed-world views and six ordinary single-chest screens.",
           "Raw unresolved table/seed witnesses precede each first open. Real server events, block contents and all 27 native menu slots are reconciled.",
           "The complete accepted crafting/panel bundle is copied unchanged. No world saves, player files, credentials or external assets are collected.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {c['scenarioId']} | {c['path']} | {c['sha256']} |" for c in screenshots]
    lines += ["","## Scope",""]+["- "+s for s in manifest["limitations"]]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in sorted(OUT.rglob("*")) if p.is_file()))
    print(json.dumps({"newNativeChestChecksPassed":not ERRORS,"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Native chest evidence validation failed")

if __name__=="__main__":main()
