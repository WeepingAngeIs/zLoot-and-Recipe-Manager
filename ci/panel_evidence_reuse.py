"""Strictly reuse completed stages, never promote their failed parent run."""
from __future__ import annotations
import hashlib
import json
from pathlib import Path

NORMAL_RUN="46939943914"
NORMAL_COMMIT="6643d584dbfd1e2efbfa661219d387d5b77207d5"
NORMAL_SHA="c18e960fa56acb1df7edd585f4ee2d3d7412d5b705300ee1adbf147627a0bdba"
NORMAL_MANIFEST_SHA="27ccce0e4bc3034d9e8e983b77531daf1caf59d4dfb2967a80fb803c0c7c9021"
NORMAL_SCENARIOS=["00-normal-world","01-normal-search","02-normal-pool","03-normal-weight-preview",
                  "04-normal-source-disabled","05-normal-recipe-disabled","06-normal-reloaded"]

def require(ok,message):
    if not ok:raise ValueError(message)
def read(path):return json.loads(path.read_text())
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def provenance(data):
    require(data["sourceCommit"]==NORMAL_COMMIT and data["runId"]==NORMAL_RUN,"Reused normal provenance differs")

def validate_normal_evidence(root,candidate):
    require(digest(root/"manifest.json")==NORMAL_MANIFEST_SHA,"Original normal-stage manifest changed")
    manifest=read(root/"manifest.json");provenance(manifest)
    require(manifest["newPanelChecksPassed"] is False
            and manifest["validationErrors"]==["Hosted compile and native scenario did not both pass"],
            "Expected explicitly failed parent run with completed normal captures")
    require(len(manifest["candidateJars"])==1 and manifest["candidateJars"][0]["sha256"]==NORMAL_SHA
            and digest(candidate)==NORMAL_SHA,"Normal-stage reuse requires the identical complete production JAR")
    for record in manifest["files"]:
        rel=Path(record["path"])
        require(not rel.is_absolute() and ".." not in rel.parts,"Invalid original normal evidence path")
        p=root/rel
        require(p.is_file() and not any(q.is_symlink() for q in (p,*p.parents))
                and p.stat().st_size==record["bytes"] and digest(p)==record["sha256"],"Original normal evidence changed: "+str(rel))
    reports=root/"results/panel"
    client=read(reports/"client-panel.json");provenance(client)
    require(client["passed"] is False and client["complete"] is False
            and client["failedStep"]=="Close through the native control"
            and client["failure"].startswith("java.lang.NullPointerException: Cannot invoke")
            and "Screen.mouseReleased" in client["failure"] and 'MC.screen" is null' in client["failure"],
            "Parent failure is not the known post-Close fixture release bug")
    require(client["nativeScreenMouseHits"]>=11 and client["directServerBridgeUsed"] is False
            and client["viewInjectionUsed"] is False
            and "Native mouse hit accepted: Close" in client["checks"],"Normal native control path was incomplete")
    captures=[]
    for scenario in NORMAL_SCENARIOS:
        matches=[c for c in client["captures"] if c["scenarioId"]==scenario]
        require(len(matches)==1,"Missing completed normal capture: "+scenario)
        capture=matches[0];provenance(capture)
        proof=capture["nativePanelProof"];provenance(proof)
        p=root/"screenshots/panel"/(scenario+".png")
        require(proof["passed"] is True and proof["originalPngReadOnly"] is True
                and capture["integratedServer"] is False and (capture["guiWidth"],capture["guiHeight"])==(640,360)
                and p.stat().st_size==capture["bytes"] and digest(p)==capture["sha256"],"Incomplete original normal proof")
        require("Completed: Original capture: "+scenario in client["checks"],"Normal capture did not finish")
        captures.append(capture)
    states=read(reports/"panel-server-states.json");provenance(states)
    require([s["stage"] for s in states["states"]]==["baseline","weight-applied","source-and-recipe-disabled","native-reload"],
            "Missing completed normal server states")
    for row in states["states"]:
        provenance(row);s=row["state"]
        require(s["consistent"] and s["unrelatedDiamondCount"]==1
                and s["selectedDiamondCount"]+s["selectedEmeraldCount"]==384,"Normal actual server behavior differs")
    baseline,weighted,disabled,reloaded=[r["state"] for r in states["states"]]
    require(baseline["ruleCount"]==0 and weighted["ruleCount"]==1 and weighted["selectedWeight"]==2
            and weighted["recipeLoaded"] and weighted["craftingMatches"],"Native normal weight change did not pass")
    for state in (disabled,reloaded):
        require(state["ruleCount"]==2 and state["selectedWeight"]==0 and not state["recipeLoaded"]
                and not state["craftingMatches"] and state["selectedDiamondCount"]==0
                and state["selectedEmeraldCount"]==384,"Normal native restrictions did not pass")
    require(disabled["rulesHash"]==reloaded["rulesHash"] and disabled["diskRulesSha256"]==reloaded["diskRulesSha256"],
            "Normal reload changed the saved restrictions")
    reload=read(reports/"panel-reloaded.json");provenance(reload)
    require(reload["passed"] is True and reload["nativeReloadCalls"]==1 and reload["state"]==reloaded,
            "Ordinary native reload was incomplete")
    for kind in ("server","addon-client"):
        identity=read(reports/("identity-"+kind+"-panel.json"));provenance(identity)
        require(identity["status"]=="passed" and identity["minecraft"]=="1.21.1" and identity["neoforge"]=="21.1.249"
                and identity["javaFeature"]==21 and identity["productionJar"]["sha256"]==NORMAL_SHA
                and all(c["codeSourceMatchesJar"] and c["resourceBytesMatchJar"] for c in identity["classOrigins"]),
                "Normal exact runtime identity differs")
    return {"runId":NORMAL_RUN,"sourceCommit":NORMAL_COMMIT,
            "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+NORMAL_RUN,
            "manifestSha256":NORMAL_MANIFEST_SHA,"sameProductionJar":True,"candidateSha256":NORMAL_SHA,
            "parentRunPassed":False,"completedNormalStagesPassed":True,"captures":captures,
            "scope":"Only seven completed normal-size captures, native edits and ordinary reload are reused. The parent run failed later in fixture mouse release after Close; it did not reach compact or rollback checks."}
