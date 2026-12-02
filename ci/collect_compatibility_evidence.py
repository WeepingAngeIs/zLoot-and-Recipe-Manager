#!/usr/bin/env python3
"""Allowlisted original captures/results, plus the unchanged previously green bundle."""
from __future__ import annotations
import hashlib
import json
import os
from pathlib import Path
import shutil

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/"compatibility-evidence"
COORD=ROOT/"compat-coordination"
RUN=os.environ.get("GITHUB_RUN_ID","unknown")
COMMIT=os.environ.get("GITHUB_SHA","unknown")
RECORDS=[]
ERRORS=[]

def require(ok,message):
    if not ok:raise ValueError(message)

def digest(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def read(p):return json.loads(p.read_text())
def copy(src,dst):
    require(src.is_file() and not src.is_symlink(),"Only original regular files can be collected")
    target=OUT/dst
    require(not target.exists(),"Duplicate evidence path")
    target.parent.mkdir(parents=True,exist_ok=True)
    shutil.copyfile(src,target)
    record={"path":dst.as_posix(),"bytes":target.stat().st_size,"sha256":digest(target),"copiedWithoutModification":True}
    RECORDS.append(record)
    return record

def main():
    require(os.environ.get("GITHUB_ACTIONS")=="true","Hosted collector only")
    require(not OUT.exists(),"Refusing to overwrite evidence")
    OUT.mkdir()
    candidates=[]
    for jar in sorted((ROOT/"build/libs").glob("*.jar")):
        if not jar.name.endswith("-sources.jar"):candidates.append(copy(jar,Path("candidate-jar")/jar.name))
    prior=ROOT/"prior-green-evidence"
    reused=None
    try:
        m=read(prior/"manifest.json")
        require(m["runId"]=="46576871027" and m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager","Wrong prior source")
        c=m["candidateJars"][0]
        require(len(candidates)==1 and c["allEvidenceChecksSuccessful"] is True and not m["evidenceValidationErrors"],"Missing green prior verification")
        require(c["sha256"]==candidates[0]["sha256"] and c["bytes"]==candidates[0]["bytes"],"Prior green results tested a different production JAR")
        sums=(prior/"SHA256SUMS.txt").read_text().splitlines()
        approved=[]
        for line in sums:
            sha,name=line.split("  ",1);rel=Path(name)
            require(not rel.is_absolute() and ".." not in rel.parts,"Invalid prior evidence path")
            require(rel.parts[0] in {"candidate-jar","results","logs","reused-visual","README.md","manifest.json"},"Unexpected prior data category")
            p=prior/rel
            require(not p.is_symlink() and p.is_file() and digest(p)==sha,"Prior original file digest differs")
            approved.append(rel)
        for rel in approved:copy(prior/rel,Path("prior-green/46576871027-attempt-1")/rel)
        copy(prior/"SHA256SUMS.txt",Path("prior-green/46576871027-attempt-1/SHA256SUMS.txt"))
        reused={"runId":"46576871027","sourceCommit":m["testedCommit"],"runUrl":m["runUrl"],
                "scope":"Previous 29 unit tests and 149-assertion headless scenario; prior visual captures retain their own run46573631776 metadata",
                "manifestSha256":digest(prior/"manifest.json"),"sameProductionJar":True}
    except Exception as e:ERRORS.append("Prior green reuse: "+str(e))
    names=["orchestration.json","server-first.json","server-restart.json","server-stopped-first.json","server-stopped-restart.json",
           "identity-server-first.json","identity-server-restart.json","identity-addon-client-edit.json","identity-addon-client-restart.json",
           "identity-bare-client-noaddon.json","client-edit.json","client-noaddon.json","client-restart.json",
           "concurrency-external-first.json","concurrency-manager-first.json","reload-held-external-first.json","reload-held-manager-first.json"]
    reports={}
    for name in names:
        p=COORD/name
        if p.is_file():
            reports[name]=read(p);copy(p,Path("results/dedicated")/name)
    screenshots=[]
    for phase in ("edit","restart","noaddon"):
        game=ROOT/("run-compatibility-client-"+phase)
        report=reports.get("client-"+phase+".json",{})
        expected={c["scenarioId"]:c for c in report.get("captures",[])}
        for p in sorted((game/"screenshots").glob("*.png")):
            require(p.stem in expected,"Native capture has no scenario metadata")
            r=copy(p,Path("screenshots/dedicated")/p.name);detail=expected[p.stem]
            require(r["sha256"]==detail["sha256"] and r["bytes"]==detail["bytes"],"Original PNG differs from capture record")
            require(p.read_bytes()[:8]==b"\x89PNG\r\n\x1a\n","Invalid PNG signature")
            r.update({"scenarioId":p.stem,"originalCapture":detail,"sourceCommit":COMMIT,"runId":RUN,
                      "scope":"Real rendered dedicated-server client, not a headless screenshot"})
            screenshots.append(r)
    for p in sorted((ROOT/"compatibility-logs").glob("*.log")):copy(p,Path("logs/dedicated")/p.name)
    outcomes={"compile":os.environ.get("COMPAT_COMPILE_OUTCOME"),"dedicatedScenario":os.environ.get("COMPAT_SCENARIO_OUTCOME")}
    passed=outcomes["compile"]=="success" and outcomes["dedicatedScenario"]=="success"
    if passed:
        try:
            for name in ["orchestration.json","server-first.json","server-restart.json","client-edit.json","client-restart.json","client-noaddon.json"]:
                require(reports[name]["passed"] is True,"Missing complete passing report: "+name)
            for kind,phase in [("server","first"),("server","restart"),("addon-client","edit"),("addon-client","restart"),("bare-client","noaddon")]:
                d=reports["identity-"+kind+"-"+phase+".json"]
                require(d["status"]=="passed" and d["minecraft"]=="1.21.1" and d["neoforge"]=="21.1.249" and d["javaFeature"]==21,"Runtime target differs")
                require(d["sourceCommit"]==COMMIT and d["runId"]==RUN,"Runtime provenance differs")
                require(all(c["codeSourceMatchesJar"] and c["resourceBytesMatchJar"] for c in d["classOrigins"]),"Archive class proof failed")
                if kind!="bare-client":
                    require(d["addonLoaded"] is True and d["productionJar"]["sha256"]==candidates[0]["sha256"],"Exact production archive proof differs")
                else:require(d["addonLoaded"] is False and d["addonClassResourceAbsent"] is True,"Optional addon was present on the control client")
            for phase,count in [("edit",10),("restart",4),("noaddon",2)]:
                d=reports["client-"+phase+".json"]
                require(d["complete"] is True and len(d["captures"])==count and len(d["plannedCaptures"])==count,"Missing original scenarios: "+phase)
                require({c["scenarioId"] for c in d["captures"]}==set(d["plannedCaptures"]),"Scenario plan differs from original captures")
                require(d["directServerBridgeUsed"] is False and d["viewInjectionUsed"] is False,"Client substituted server state")
            require(reports["client-edit.json"]["normalReconnectCompleted"] is True,"Normal reconnect unverified")
            require(reports["orchestration.json"]["serverProcessRestartVerified"] and reports["orchestration.json"]["clientProcessRestartVerified"],"Process restart unverified")
            for order in ("external-first","manager-first"):
                require(reports["concurrency-"+order+".json"]["passed"] is True,"Concurrent reload case did not pass")
            require(len(screenshots)==16,"Expected sixteen new original captures")
        except Exception as e:ERRORS.append("Dedicated proof: "+str(e))
    manifest={"schemaVersion":1,"artifactName":"loot-recipe-manager-dedicated-evidence-"+RUN+"-attempt-"+os.environ.get("GITHUB_RUN_ATTEMPT","1"),
              "repository":"WeepingAngeIs/zLoot-and-Recipe-Manager","sourceCommit":COMMIT,"runId":RUN,
              "runUrl":"https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/actions/runs/"+RUN,
              "stepOutcomes":outcomes,"candidateJars":candidates,"previousGreenEvidence":reused,
              "newDedicatedChecksPassed":passed and not ERRORS,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"files":RECORDS,
              "limitations":["Original public fixture with vanilla items, not the complete live Unyielding mod set",
                             "Loopback TCP with offline synthetic identities; not internet latency, online authentication, proxies or private server data",
                             "Optional client means NeoForge plus the independent automation fixture, with the manager JAR absent",
                             "Concurrent reload tests use a bounded delayed fixture listener and normal /reload, with actual client preview/apply requests",
                             "Headless prior results have no screenshots; every original capture retains its actual source/run/scope"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Dedicated compatibility evidence","",f"Run: {manifest['runUrl']}",f"Source: {COMMIT}","",
           f"Dedicated checks passed: {manifest['newDedicatedChecksPassed']}",
           "The previous green bundle is preserved unchanged under prior-green/46576871027-attempt-1/. Its screenshots retain their original run46573631776 provenance.",
           "Headless server logs/results have no screenshot. New PNGs are native clients connected to separate dedicated-server JVMs.","",
           "| Scenario | Original PNG | SHA-256 |","| --- | --- | --- |"]
    for r in screenshots:lines.append(f"| {r['scenarioId']} | {r['path']} | {r['sha256']} |")
    lines+=["","## Scope limits",""]+["- "+x for x in manifest["limitations"]]
    if ERRORS:lines+=["","## Validation errors",""]+["- "+x for x in ERRORS]
    (OUT/"README.md").write_text("\n".join(lines)+"\n")
    paths=sorted(p for p in OUT.rglob("*") if p.is_file())
    (OUT/"SHA256SUMS.txt").write_text("".join(digest(p)+"  "+p.relative_to(OUT).as_posix()+"\n" for p in paths))
    print(json.dumps({"newDedicatedChecksPassed":manifest["newDedicatedChecksPassed"],"newOriginalCaptures":len(screenshots),"validationErrors":ERRORS}))
    if ERRORS:raise SystemExit("Evidence validation failed")

if __name__=="__main__":main()
