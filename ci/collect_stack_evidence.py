#!/usr/bin/env python3
"""One named artifact; original stack PNGs and byte-preserved previous green evidence."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/"stack-evidence"
COORD=ROOT/"compat-coordination"
RUN=os.environ.get("GITHUB_RUN_ID","unknown")
COMMIT=os.environ.get("GITHUB_SHA","unknown")
PRIOR_RUN="46838468944"
PRIOR_COMMIT="227747bd619d34ff5c3b800259d6daa61820bac8"
STAGES=["upper-wins","unchanged-reload","lower-wins","conditional-top","restored-upper"]
FILES=[]
ERRORS=[]

def require(ok,message):
    if not ok:raise ValueError(message)
def read(path):return json.loads(path.read_text())
def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def copy(src,relative):
    require(src.is_file() and not src.is_symlink(),"Only original regular files may be collected")
    dst=OUT/relative
    require(not dst.exists(),"Duplicate evidence path")
    dst.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(src,dst)
    record={"path":relative.as_posix(),"bytes":dst.stat().st_size,"sha256":digest(dst),"copiedWithoutModification":True}
    FILES.append(record)
    return record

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
                and m["newDedicatedChecksPassed"] is True and not m["validationErrors"],"Previous complete green identity differs")
        require(len(candidates)==1 and candidates[0]["sha256"]==m["candidateJars"][0]["sha256"]
                =="1508f0b67ad5239c0de6ff87b58c79e77ec633171d1349730ca23df72c15b37d"
                and candidates[0]["bytes"]==99765,"Candidate differs from tested beta.2")
        prefix=Path("prior-green")/(PRIOR_RUN+"-attempt-1")
        for line in (prior/"SHA256SUMS.txt").read_text().splitlines():
            sha,name=line.split("  ",1);rel=Path(name)
            require(not rel.is_absolute() and ".." not in rel.parts,"Invalid previous evidence path")
            require(rel.parts[0] in {"candidate-jar","results","logs","screenshots","prior-green","before-fix","manifest.json","README.md"},"Unexpected previous evidence category")
            require(digest(prior/rel)==sha,"Previous original digest differs: "+name)
            copy(prior/rel,prefix/rel)
        copy(prior/"SHA256SUMS.txt",prefix/"SHA256SUMS.txt")
        reused={"runId":PRIOR_RUN,"sourceCommit":PRIOR_COMMIT,"runUrl":m["runUrl"],"sameProductionJar":True,
                "manifestSha256":digest(prior/"manifest.json"),
                "scope":"Previously passing beta.2 targeted lifecycle and nested regression bundle, unchanged and not rerun; all original captures keep their own run/scope"}
    except Exception as e:ERRORS.append("Reuse validation: "+str(e))
    names=["stack-inputs.json","stack-orchestration.json","server-stack.json","server-stopped-stack.json",
           "identity-server-stack.json","identity-addon-client-stack.json","client-stack.json","client-stack-observations.json"]
    names+=["stack-state-"+stage+".json" for stage in STAGES]
    reports={}
    for name in names:
        if (COORD/name).is_file():
            reports[name]=read(COORD/name);copy(COORD/name,Path("results/stack")/name)
    inputs=ROOT/"ci/fixtures/stack-precedence"
    for p in sorted(inputs.rglob("*")):
        if p.is_file():copy(p,Path("inputs/original-public-stack")/p.relative_to(inputs))
    screenshots=[]
    expected={c["scenarioId"]:c for c in reports.get("client-stack.json",{}).get("captures",[])}
    for p in sorted((ROOT/"run-compatibility-client-stack/screenshots").glob("*.png")):
        try:
            require(p.stem in expected,"Native PNG has no scenario metadata")
            detail=expected[p.stem]
            require(digest(p)==detail["sha256"] and p.stat().st_size==detail["bytes"],"Original capture digest differs")
            require(p.read_bytes()[:8]==b"\x89PNG\r\n\x1a\n","Invalid native PNG")
            record=copy(p,Path("screenshots/stack")/p.name)
            record.update({"scenarioId":p.stem,"originalCapture":detail,"sourceCommit":COMMIT,"runId":RUN,
                           "scope":"Actual rendered client connected over TCP to a separate dedicated server; no injected view"})
            screenshots.append(record)
        except Exception as e:ERRORS.append("Capture validation: "+str(e))
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/stack")/p.name)
    outcomes={"compile":os.environ.get("STACK_COMPILE_OUTCOME"),"scenario":os.environ.get("STACK_SCENARIO_OUTCOME")}
    passed=all(v=="success" for v in outcomes.values())
    if passed:
        try:
            for name in ["stack-orchestration.json","server-stack.json","client-stack.json"]:
                require(reports[name]["passed"] is True,"Incomplete passing report: "+name)
            require(reports["server-stopped-stack.json"]["normalServerStoppedEvent"] is True,"Server did not stop normally")
            for kind in ("server","addon-client"):
                d=reports["identity-"+kind+"-stack.json"]
                require(d["status"]=="passed" and d["sourceCommit"]==COMMIT and d["runId"]==RUN,"Runtime identity provenance differs")
                require(d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Runtime target differs")
                require(d["productionJar"]["sha256"]==candidates[0]["sha256"] and all(x["codeSourceMatchesJar"] and x["resourceBytesMatchJar"] for x in d["classOrigins"]),"Packaged archive proof differs")
            server=reports["server-stack.json"];client=reports["client-stack.json"]
            require(server["complete"] is True and client["complete"] is True,"Incomplete scenario")
            require([s["stage"] for s in server["states"]]==STAGES,"Missing server comparisons")
            observed=reports["client-stack-observations.json"]["states"]
            require([s["stage"] for s in observed]==STAGES and all(s["passed"] for s in observed),"Missing actual client comparisons")
            for s,c in zip(server["states"],observed):
                require(s["consistent"] and s["reloadCompletedSuccessfully"] and s["nativeReloadCalls"]==1 and s["ruleCount"]==0,"Unsettled or changed manager rules")
                require(s["effectiveDigest"]==c["serverEffectiveDigest"],"Client observed a different server generation")
                require(s["actualBehavior"]["craftingOutput"]==c["clientCraftingOutput"] and s["actualBehavior"]["craftingCount"]==c["clientCraftingCount"],"Client/server recipe mismatch")
                require(s["effective"]["tagMembers"]==c["clientTagMembers"],"Client/server tag mismatch")
            require(server["states"][0]["effectiveDigest"]==server["states"][1]["effectiveDigest"]==server["states"][4]["effectiveDigest"],"Same/restored stack differs from baseline")
            require(client["directServerBridgeUsed"] is False and client["viewInjectionUsed"] is False,"Client substituted a server view")
            require(len(screenshots)==15 and len(client["captures"])==len(client["plannedCaptures"])==15,"Expected fifteen new native captures")
            require({s["scenarioId"] for s in screenshots}==set(client["plannedCaptures"]),"Original scenarios differ from plan")
        except Exception as e:ERRORS.append("Stack proof: "+str(e))
    limitations=["Original public vanilla-item fixture layers only, not approved private/current Unyielding packs or full-pack parity",
                 "Loopback TCP, offline synthetic profile, separate server/client JVMs",
                 "Pack reordering uses vanilla reloadResources; unchanged-stack case uses the ordinary /reload command",
                 "No manager edits, migrations, inventory grants or quest changes in this fixture",
                 "Actual generated loot is compared using 64 deterministic seeds, not an odds estimate",
                 "Previously passing headless results have no screenshots; prior layout demos and captures retain their original run/scope"]
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-stack-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,
              "candidateJars":candidates,"stepOutcomes":outcomes,"newStackChecksPassed":passed and not ERRORS,
              "previousGreenEvidence":reused,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"files":FILES,"limitations":limitations}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Public recipe/loot stack evidence","",f"Run: {manifest['runUrl']}",f"Source: {COMMIT}","",
           f"New stack checks passed: {manifest['newStackChecksPassed']}",
           "Previous green evidence is preserved unchanged under prior-green/46838468944-attempt-1/.",
           "New PNGs are original native clients connected to the dedicated server; no view injection.",
           "Headless prior checks have logs/results and no screenshot. Prior demos are separately labelled.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    lines += [f"| {r['scenarioId']} | {r['path']} | {r['sha256']} |" for r in screenshots]
    lines += ["","## Limits",""]+["- "+s for s in limitations]
    if ERRORS:lines+=["","## Validation errors",""]+["- "+s for s in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    paths=sorted(p for p in OUT.rglob("*") if p.is_file())
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in paths))
    print(json.dumps({"newStackChecksPassed":manifest["newStackChecksPassed"],"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Evidence validation failed")

if __name__=="__main__":main()
