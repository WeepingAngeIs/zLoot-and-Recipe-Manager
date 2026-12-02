#!/usr/bin/env python3
"""One named artifact of original native panel captures and honestly scoped prior results."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil
from run_world_visible_editor import compare_archives,PRIOR_RUN,PRIOR_COMMIT,PRIOR_SHA,NORMAL_DIR,PRIOR_DIR
from panel_evidence_reuse import NORMAL_RUN,NORMAL_COMMIT,validate_normal_evidence

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/"panel-evidence"
COORD=ROOT/"compat-coordination"
RUN=os.environ.get("GITHUB_RUN_ID","unknown")
COMMIT=os.environ.get("GITHUB_SHA","unknown")
FILES=[];ERRORS=[]
SCENARIOS=["00-normal-world","01-normal-search","02-normal-pool","03-normal-weight-preview",
           "04-normal-source-disabled","05-normal-recipe-disabled","06-normal-reloaded",
           "07-compact-world","08-compact-pool","09-compact-weight-entry","10-compact-weight-preview-top",
           "11-compact-weight-preview-bottom","12-compact-rollback-preview","13-compact-rollback-bottom",
           "14-compact-restored","15-compact-closed"]

def require(ok,message):
    if not ok:raise ValueError(message)
def read(path):return json.loads(path.read_text())
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def copy(src,relative):
    require(src.is_file() and not src.is_symlink(),"Only original regular evidence files may be collected")
    require(not relative.is_absolute() and ".." not in relative.parts,"Invalid evidence path")
    dst=OUT/relative;require(not dst.exists(),"Duplicate evidence path")
    dst.parent.mkdir(parents=True,exist_ok=True);shutil.copyfile(src,dst)
    r={"path":relative.as_posix(),"bytes":dst.stat().st_size,"sha256":digest(dst),"copiedWithoutModification":True}
    FILES.append(r);return r
def provenance(d,run=RUN,commit=COMMIT):
    require(d["sourceCommit"]==commit and d["runId"]==run,"Evidence provenance differs")

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true","Hosted collector only")
    require(not OUT.exists(),"Refusing to overwrite original evidence")
    OUT.mkdir()
    candidates=[copy(p,Path("candidate-jar")/p.name) for p in sorted((ROOT/"build/libs").glob("*.jar")) if not p.name.endswith("-sources.jar")]
    comparison=None;reused=None;normal=None;normal_screenshots=[]
    try:
        prior=PRIOR_DIR;m=read(prior/"manifest.json")
        require(m["runId"]==PRIOR_RUN and m["sourceCommit"]==PRIOR_COMMIT and m["newRecoveryChecksPassed"] is True
                and not m["validationErrors"] and m["candidateJars"][0]["sha256"]==PRIOR_SHA,"Previous green bundle differs")
        require(len(candidates)==1,"Expected one new packaged candidate")
        comparison=compare_archives(OUT/candidates[0]["path"],prior/m["candidateJars"][0]["path"])
        normal=validate_normal_evidence(NORMAL_DIR,OUT/candidates[0]["path"])
        prefix=Path("reused-normal")/(NORMAL_RUN+"-attempt-1")
        for line in (NORMAL_DIR/"SHA256SUMS.txt").read_text().splitlines():
            sha,name=line.split("  ",1);rel=Path(name)
            require(not rel.is_absolute() and ".." not in rel.parts,"Invalid prior evidence path")
            require(rel.parts[0] in {"candidate-jar","results","logs","screenshots","inputs","prior-green","before-fix","manifest.json","README.md"},
                    "Unexpected prior category")
            require(not any(p.is_symlink() for p in (NORMAL_DIR/rel).parents) and digest(NORMAL_DIR/rel)==sha,"Prior original evidence differs")
            copy(NORMAL_DIR/rel,prefix/rel)
        copy(NORMAL_DIR/"SHA256SUMS.txt",prefix/"SHA256SUMS.txt")
        normal["artifactPath"]=prefix.as_posix()
        for detail in normal["captures"]:
            path=prefix/"screenshots/panel"/detail["screenshot"]
            record=next(r for r in FILES if r["path"]==path.as_posix()).copy()
            record.update({"scenarioId":detail["scenarioId"],"sourceCommit":NORMAL_COMMIT,"runId":NORMAL_RUN,
                           "originalCapture":detail,"scope":normal["scope"]})
            normal_screenshots.append(record)
        reused={"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"sameProductionJar":False,
                "artifactPath":(prefix/"prior-green"/(PRIOR_RUN+"-attempt-1")).as_posix(),
                "previousCandidateSha256":PRIOR_SHA,"manifestSha256":digest(prior/"manifest.json"),
                "scope":"Original beta.2 results kept unchanged. All server-class bytes are compared separately; prior full-archive tests and obstructing UI captures are not relabelled beta.3 evidence."}
    except Exception as e:ERRORS.append("Prior/binary validation: "+str(e))
    names=["panel-orchestration.json","panel-archive-comparison.json","panel-server-states.json","panel-reloaded.json",
           "server-panel.json","server-ready-panel.json","server-stopped-panel.json",
           "identity-server-panel.json","identity-addon-client-panel.json","client-panel.json"]
    reports={}
    for name in names:
        if (COORD/name).is_file():
            copy(COORD/name,Path("results/panel")/name)
            try:reports[name]=read(COORD/name)
            except Exception as e:ERRORS.append("Report validation: "+name+": "+str(e))
    screenshots=[];client=reports.get("client-panel.json",{})
    expected={c["scenarioId"]:c for c in client.get("captures",[])}
    for p in sorted((ROOT/"run-compatibility-client-panel/screenshots").glob("*.png")):
        record=copy(p,Path("screenshots/panel")/p.name)
        try:
            require(p.stem in expected,"Original PNG has no completed capture metadata: "+p.name)
            detail=expected[p.stem];provenance(detail)
            require(digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Original PNG digest differs")
            require(p.read_bytes()[:8]==b"\x89PNG\r\n\x1a\n" and detail["integratedServer"] is False,"Wrong native capture scope")
            record.update({"scenarioId":p.stem,"sourceCommit":COMMIT,"runId":RUN,"originalCapture":detail,
                           "scope":"Original connected dedicated-client frame from the exact new packaged candidate; no injected view"})
            screenshots.append(record)
        except Exception as e:
            record["scope"]="Original partial diagnostic PNG; not accepted as passing scenario evidence"
            ERRORS.append("Capture validation: "+str(e))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/panel")/p.name)
    inputs=ROOT/"src/compatibility/resources/data"
    for p in sorted(inputs.rglob("*.json")):copy(p,Path("inputs/original-public-compatibility")/p.relative_to(inputs))
    outcomes={"compile":os.environ.get("PANEL_COMPILE_OUTCOME"),"scenario":os.environ.get("PANEL_SCENARIO_OUTCOME")}
    passed=all(x=="success" for x in outcomes.values())
    if not passed:ERRORS.append("Hosted compile and native scenario did not both pass")
    if passed:
        try:
            for name in ("panel-orchestration.json","server-panel.json","client-panel.json"):
                provenance(reports[name]);require(reports[name]["passed"] is True,"Incomplete report: "+name)
            require(reports["server-stopped-panel.json"]["normalServerStoppedEvent"] is True,"Server did not stop normally")
            require(comparison==reports["panel-archive-comparison.json"],"Delivered archive comparison differs from pre-launch proof")
            require(client["complete"] and client["directServerBridgeUsed"] is False and client["viewInjectionUsed"] is False,
                    "Native client used an injected view or incomplete sequence")
            require(client["compactOnly"] is True and client["nativeScreenMouseHits"]>=13,"Native compact input/control path was incomplete")
            require(normal is not None and normal["completedNormalStagesPassed"] is True
                    and reports["panel-orchestration.json"]["normalStagesRerun"] is False,"Normal-stage reuse was not verified")
            require(len(screenshots)==len(client["captures"])==len(client["plannedCaptures"])==9
                    and set(client["plannedCaptures"])==set(SCENARIOS[7:])
                    and {s["scenarioId"] for s in screenshots}==set(SCENARIOS[7:])
                    and len(normal_screenshots)==7
                    and {s["scenarioId"] for s in normal_screenshots}==set(SCENARIOS[:7]),"Missing original native scenarios")
            sizes=set();menu_count=0
            for record in normal_screenshots+screenshots:
                capture=record["originalCapture"];proof=capture["nativePanelProof"]
                provenance(proof,record["runId"],record["sourceCommit"])
                require(proof["passed"] and proof["originalPngReadOnly"],"Native visual proof incomplete")
                is_normal=int(record["scenarioId"][:2])<=6
                require((proof["pngWidth"],proof["pngHeight"])==((1280,720) if is_normal else (640,480)),"Wrong original window size")
                if "geometry" not in proof:continue
                menu_count+=1;g=proof["geometry"];pixels=proof["outsideWorldPixels"]
                sizes.add((g["guiWidth"],g["guiHeight"]))
                require(g["uncoveredWorldFraction"]>=0.35 and g["noControlOrTextOverlap"] and g["partialApplyInactive"],
                        "Panel hides too much world or controls overlap")
                require(pixels["passed"] and pixels["matchingFractionWithin3Rgb"]>=0.97
                        and pixels["meanAbsoluteRgbDifference"]<=2 and pixels["originalDistinctColors"]>=32,
                        "Outside-panel pixels do not preserve textured native world")
                require(all(c["passed"] and c["contrastRatio"]>=4.5 for c in proof["textContrast"]),"Text contrast is insufficient")
            require(sizes=={(640,360),(320,240)} and menu_count==13,"Both native sizes and all editor captures were not verified")
            states=reports["panel-server-states.json"]["states"]
            require([s["stage"] for s in states]==["baseline","source-and-recipe-disabled","backup-restored"],
                    "Missing fresh compact fixture and native rollback states")
            for s in states:
                provenance(s);state=s["state"]
                require(state["consistent"] and state["unrelatedDiamondCount"]==1
                        and state["selectedDiamondCount"]+state["selectedEmeraldCount"]==384,"Actual server behavior is inconsistent")
            baseline,disabled,restored=[s["state"] for s in states]
            require(baseline["ruleCount"]==restored["ruleCount"]==0,"Original compact state differs")
            require(disabled["ruleCount"]==2 and disabled["selectedWeight"]==0 and not disabled["recipeLoaded"]
                    and not disabled["craftingMatches"] and disabled["selectedDiamondCount"]==0 and disabled["selectedEmeraldCount"]==384,
                    "Compact rollback setup has incorrect selective restrictions")
            require(restored["selectedWeight"]==3 and restored["recipeLoaded"] and restored["craftingMatches"]
                    and restored["selectedDiamondCount"]==baseline["selectedDiamondCount"]
                    and restored["selectedEmeraldCount"]==baseline["selectedEmeraldCount"],"Native backup rollback failed")
            for kind in ("server","addon-client"):
                identity=reports["identity-"+kind+"-panel.json"];provenance(identity)
                require(identity["status"]=="passed" and identity["minecraft"]=="1.21.1" and identity["neoforge"]=="21.1.249"
                        and identity["javaFeature"]==21 and identity["productionJar"]["sha256"]==candidates[0]["sha256"],
                        "Exact packaged runtime or target differs")
                require(all(c["codeSourceMatchesJar"] and c["resourceBytesMatchJar"] for c in identity["classOrigins"]),
                        "Archive class identity differs")
        except Exception as e:ERRORS.append("Native panel proof: "+str(e))
    limitations=[
        "Original disposable vanilla-block courtyard and public loot/recipe fixtures; no private/current full-pack data",
        "Loopback TCP with a fixed synthetic profile; normal 1280x720/GUI 640x360 and compact 640x480/GUI 320x240 only",
        "Clouds and vanilla tutorial/toast prompts cleared in this disposable client before capture; no other mod is modified",
        "Original PNGs are never edited; world comparison samples the left margin, with separate geometry and text-contrast checks",
        "Seven completed normal-size captures, edits and ordinary reload are reused from run 46939943914 for the identical beta.3 JAR; its later Close-helper failure is retained and not relabelled as a green run",
        "Nine new compact captures and native rollback use a fresh disposable fixture prepared through real controls; completed normal visual/weight/reload checks are not repeated",
        "The new candidate changes only ManagerScreen classes and version metadata; all other packaged entries are byte-identical to beta.2",
        "Prior beta.2 headless results have logs/results and no screenshots; prior UI captures retain their old layout/JAR scope and do not prove this fix",
        "New native edits, ordinary reload and backup rollback run on beta.3; previous concurrent-reload/crash-recovery matrices are preserved under their actual beta.2 identity, not rerun"]
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-panel-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,
              "candidateJars":candidates,"stepOutcomes":outcomes,"newPanelChecksPassed":passed and not ERRORS,
              "archiveComparison":comparison,"previousGreenEvidence":reused,"reusedNormalEvidence":normal,"validationErrors":ERRORS,
              "newOriginalScreenshots":screenshots,"reusedNormalScreenshots":normal_screenshots,"files":FILES,"limitations":limitations}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# World-visible native editor evidence","",f"Run: {manifest['runUrl']}",f"Tested commit: {COMMIT}","",
           f"Combined panel evidence passed: {manifest['newPanelChecksPassed']}",
           "Nine new compact PNGs and seven reused completed normal PNGs use the identical packaged beta.3 JAR on dedicated servers.",
           "Normal run 46939943914 failed later in a fixture release callback after Close; only its completed normal stages are accepted.",
           "Its complete original bundle and earlier beta.2 evidence remain unchanged under reused-normal/46939943914-attempt-1/.",
           "Only allowlisted synthetic logs/reports, original PNGs, fixture inputs and candidate archives are included; no worlds or player files.","",
           "| Scenario | Actual run | Original PNG | SHA-256 |","| --- | --- | --- | --- |"]
    lines += [f"| {r['scenarioId']} | {r['runId']} | {r['path']} | {r['sha256']} |" for r in normal_screenshots+screenshots]
    lines += ["","## Scope and limits",""]+["- "+s for s in limitations]
    if ERRORS:lines += ["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    paths=sorted(p for p in OUT.rglob("*") if p.is_file())
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in paths))
    print(json.dumps({"newPanelChecksPassed":manifest["newPanelChecksPassed"],"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Native panel evidence validation failed")

if __name__=="__main__":main()
