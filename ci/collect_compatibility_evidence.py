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
PRIOR_RUN="46837443554"
PRIOR_COMMIT="6f9f7b319f015493acbce3a9316eacfe08e4ce24"
PRIOR_DEST=Path("prior-green")/(PRIOR_RUN+"-attempt-1")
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

def before_fix():
    """Retain a labelled subset of originals; this is a failed older binary."""
    root=ROOT/"before-fix-evidence"
    m=read(root/"manifest.json")
    require(m["runId"]=="46836135730" and m["sourceCommit"]=="91fe01abc12d9e904590a276ecc8827144265a8c"
            and m["newDedicatedChecksPassed"] is False,"Wrong before-fix reproduction")
    old=m["candidateJars"][0]
    require(old["sha256"]=="417692007ccf2f088417ecfd4bc15b813b191ebef079a6047487ab245c30e168","Wrong failed baseline JAR")
    case=read(root/"results/dedicated/concurrency-external-first.json")
    require(case["passed"] is False and case["settledState"]["consistent"] is False
            and case["settledState"]["selectedWeight"]==0 and case["settledState"]["expectedWeight"]==1,"Missing reproduced discrepancy")
    sums={name:sha for sha,name in (line.split("  ",1) for line in (root/"SHA256SUMS.txt").read_text().splitlines())}
    paths=["manifest.json",old["path"],"results/dedicated/concurrency-external-first.json",
           "results/dedicated/client-edit.json","results/dedicated/server-first.json",
           "results/dedicated/identity-addon-client-edit.json","results/dedicated/identity-server-first.json",
           "logs/dedicated/server-first-latest.log","logs/dedicated/server-first-debug.log",
           "screenshots/dedicated/failure-edit.png"]
    captures=read(root/"results/dedicated/client-edit.json")["captures"]
    capture=next(c for c in captures if c["scenarioId"]=="failure-edit")
    originals=[]
    for name in paths:
        rel=Path(name)
        require(not rel.is_absolute() and ".." not in rel.parts and digest(root/rel)==sums[name],"Before-fix original digest differs")
        originals.append(copy(root/rel,Path("before-fix/46836135730-attempt-1")/rel))
    require(capture["sha256"]==sums["screenshots/dedicated/failure-edit.png"],"Before-fix PNG metadata differs")
    return {"runId":m["runId"],"sourceCommit":m["sourceCommit"],"runUrl":m["runUrl"],
            "candidateSha256":old["sha256"],"originalCapture":capture,"files":originals,
            "scope":"Failed beta.1 reproduction, not beta.2 passing evidence. Subset of unchanged originals from the full source artifact; its 25-second fixture release fired."}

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
        require(m["runId"]==PRIOR_RUN and m["testedCommit"]==PRIOR_COMMIT
                and m["repository"]=="WeepingAngeIs/zLoot-and-Recipe-Manager","Wrong prior source")
        c=m["candidateJars"][0]
        require(len(candidates)==1 and c["allEvidenceChecksSuccessful"] is True and not m["evidenceValidationErrors"],"Missing green prior verification")
        require(c["sha256"]==candidates[0]["sha256"] and c["bytes"]==candidates[0]["bytes"],"Prior green results tested a different production JAR")
        sums=(prior/"SHA256SUMS.txt").read_text().splitlines()
        approved=[]
        for line in sums:
            sha,name=line.split("  ",1);rel=Path(name)
            require(not rel.is_absolute() and ".." not in rel.parts,"Invalid prior evidence path")
            require(rel.parts[0] in {"candidate-jar","results","logs","screenshots","reused-visual","README.md","manifest.json"},"Unexpected prior data category")
            p=prior/rel
            require(not p.is_symlink() and p.is_file() and digest(p)==sha,"Prior original file digest differs")
            approved.append(rel)
        for rel in approved:copy(prior/rel,PRIOR_DEST/rel)
        copy(prior/"SHA256SUMS.txt",PRIOR_DEST/"SHA256SUMS.txt")
        reused={"runId":PRIOR_RUN,"sourceCommit":m["testedCommit"],"runUrl":m["runUrl"],
                "scope":"Completed matching core/server and native visual stages; every original retains the source manifest's actual run and scope",
                "effectiveCheckOutcomes":m["effectiveCheckOutcomes"],
                "headlessUnitCounts":next(s["reportedCounts"] for s in m["stages"] if s["scope"]=="headless-core-unit-tests"),
                "manifestSha256":digest(prior/"manifest.json"),"sameProductionJar":True}
    except Exception as e:ERRORS.append("Prior green reuse: "+str(e))
    reproduction=None
    try:reproduction=before_fix()
    except Exception as e:ERRORS.append("Before-fix reproduction: "+str(e))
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
              "stepOutcomes":outcomes,"candidateJars":candidates,"previousGreenEvidence":reused,"beforeFixReproduction":reproduction,
              "newDedicatedChecksPassed":passed and not ERRORS,"validationErrors":ERRORS,"newOriginalScreenshots":screenshots,"files":RECORDS,
              "limitations":["Original public fixture with vanilla items, not the complete live Unyielding mod set",
                             "Loopback TCP with offline synthetic identities; not internet latency, online authentication, proxies or private server data",
                             "Optional client means NeoForge plus the independent automation fixture, with the manager JAR absent",
                             "Concurrent reload tests use a bounded delayed fixture listener and normal /reload, with actual client preview/apply requests",
                             "Headless prior results have no screenshots; every original capture retains its actual source/run/scope"]}
    (OUT/"manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
    lines=["# Dedicated compatibility evidence","",f"Run: {manifest['runUrl']}",f"Source: {COMMIT}","",
           f"Dedicated checks passed: {manifest['newDedicatedChecksPassed']}",
           f"The matching green bundle is preserved unchanged under {PRIOR_DEST}/. Its screenshots retain their own original run and scope.",
           "A labelled subset under before-fix/46836135730-attempt-1/ preserves the failed beta.1 reproduction and original failure capture. It is not evidence of a passing beta.2 test.",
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
