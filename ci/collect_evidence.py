#!/usr/bin/env python3
"""Collect a single honest evidence bundle on the hosted runner; never run Minecraft.

Only allowlisted files from disposable CI directories are copied. Original PNGs
are copied byte-for-byte. No worlds, playerdata, configs, assets or credentials
are included. This script is not a substitute for any test result.
"""
from __future__ import annotations

import copy
import hashlib
import json
import os
from pathlib import Path
import shutil
import xml.etree.ElementTree as ET

from prepare_layout_reuse import (
    PRIOR_ARTIFACT, PRIOR_RUN, PRIOR_VISUAL_REVIEW_ACCEPTED,
    PRIOR_VISUAL_REVIEW_REASON, PRIOR_INGAME_REVIEW_ACCEPTED,
    PRIOR_INGAME_REVIEW_REASON, load_valid_layout, load_valid_ingame,
)


ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "ci-evidence"


def digest(path: Path) -> str:
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def copy_original(source: Path, destination: Path) -> dict:
    if source.is_symlink() or not source.is_file():
        raise ValueError(f"Evidence source is not a regular file: {source.relative_to(ROOT)}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, destination)
    source_hash = digest(source)
    if digest(destination) != source_hash:
        raise ValueError("Evidence copy differed from original")
    return {
        "path": destination.relative_to(OUT).as_posix(),
        "originalPath": source.relative_to(ROOT).as_posix(),
        "bytes": source.stat().st_size,
        "sha256": source_hash,
        "copiedWithoutModification": True,
    }


def load_json(path: Path) -> dict | None:
    if not path.is_file() or path.is_symlink():
        return None
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else None
    except (ValueError, OSError):
        return None


def runtime_identity(directory: str, label: str, expected_kind: str, candidates: list[dict]) -> dict:
    path = ROOT / directory / "runtime-identity.json"
    report = load_json(path)
    errors = []
    if report is None:
        errors.append("Runtime identity report is missing or invalid")
    elif len(candidates) != 1:
        errors.append("Exactly one production JAR is required for runtime linkage")
    else:
        expected = candidates[0]
        observed = report.get("productionJar", {})
        for key, value in {
            "status": "passed", "runtimeKind": expected_kind,
            "minecraft": "1.21.1", "neoforge": "21.1.249", "javaFeature": 21,
            "sourceCommit": os.environ["GITHUB_SHA"],
            "workflowRun": os.environ["GITHUB_RUN_ID"],
        }.items():
            if report.get(key) != value:
                errors.append(f"Runtime identity field did not match: {key}")
        for key, value in {"file": Path(expected["path"]).name,
                           "sha256": expected["sha256"], "bytes": expected["bytes"]}.items():
            if observed.get(key) != value:
                errors.append(f"Loaded production JAR did not match artifact: {key}")
        origins = report.get("classOrigins", [])
        required_classes = {
            "dev.anya.lootrecipe.ManagerService", "dev.anya.lootrecipe.RuntimeHooks",
            "dev.anya.lootrecipe.core.RuleEngine",
            "dev.anya.lootrecipe.gametest.RuntimeIdentityProbe",
            "dev.anya.lootrecipe.gametest.ManagerTestMod",
        }
        if expected_kind.startswith("client-"):
            required_classes.add("dev.anya.lootrecipe.smoke.ClientSmokeMod")
        proven_classes = {entry.get("class") for entry in origins if isinstance(entry, dict)
                          and entry.get("codeSourceMatchesJar") is True
                          and entry.get("resourceBytesMatchJar") is True}
        if not required_classes.issubset(proven_classes):
            errors.append("Required archive class-origin checks are incomplete")
    return {
        "verifiedAgainstArtifact": not errors,
        "expectedRuntimeKind": expected_kind,
        "productionJar": report.get("productionJar") if report else None,
        "report": copy_original(path, OUT / "results" / label / path.name) if path.is_file() else None,
        "errors": errors,
        "scope": "Loaded archive identity only; scenario outcomes are separate checks",
    }


def gather_visual(directory: str, label: str, result_name: str, outcome: str, in_world: bool,
                  identity: dict) -> dict:
    run_dir = ROOT / directory
    result = load_json(run_dir / result_name)
    capture_index = load_json(run_dir / "capture-index.json")
    scenario_details = {}
    planned_scenarios = []
    for document in (capture_index, result):
        if document:
            if isinstance(document.get("plannedScenarios"), list):
                planned_scenarios = document["plannedScenarios"]
            for entry in document.get("scenarios", []):
                if isinstance(entry, dict) and isinstance(entry.get("screenshot"), str):
                    scenario_details[Path(entry["screenshot"]).name] = entry
    screenshots = []
    for path in sorted((run_dir / "screenshots").glob("*.png")):
        copied = copy_original(path, OUT / "screenshots" / label / path.name)
        copied["scenarioId"] = path.stem
        copied["scope"] = "actual-disposable-world-server-view" if in_world else "synthetic-client-layout-demo-no-world"
        copied["renderedBy"] = "Minecraft 1.21.1 client on hosted Xvfb"
        copied["scenarioDetails"] = scenario_details.get(path.name)
        copied["scenarioMetadataAvailable"] = path.name in scenario_details
        with path.open("rb") as original_png:
            copied["pngSignatureValid"] = original_png.read(8) == b"\x89PNG\r\n\x1a\n"
        copied["matchesCaptureDigest"] = (copied["scenarioDetails"] or {}).get("sha256") == copied["sha256"]
        copied["productionJar"] = identity["productionJar"]
        copied["packagedRuntimeVerified"] = identity["verifiedAgainstArtifact"]
        if in_world and (copied["scenarioDetails"] or {}).get("stage") == "WORLD":
            copied["scope"] = "actual-disposable-world-context"
        elif in_world and (copied["scenarioDetails"] or {}).get("actualClientRequestResponse") is True:
            copied["scope"] = "actual-disposable-world-client-request-response-view"
        screenshots.append(copied)
    observed_ids = {screenshot["scenarioId"] for screenshot in screenshots}
    valid_plan = bool(planned_scenarios) and all(
        isinstance(name, str) and bool(name.strip()) for name in planned_scenarios
    )
    valid_plan = valid_plan and len(set(planned_scenarios)) == len(planned_scenarios)
    missing = [name for name in planned_scenarios if isinstance(name, str) and name not in observed_ids]
    verified_visual_stage = bool(
        outcome == "success"
        and result and result.get("passed") is True
        and (in_world or (result.get("originalScreenshotTextContrastChecked") is True
             and all((screenshot["scenarioDetails"] or {}).get("pixelContrast", {}).get("passed") is True
                     for screenshot in screenshots)))
        and (not in_world or (result.get("worldOpened") is True and result.get("complete") is True
             and result.get("disconnectRejoin", {}).get("completed") is True
             and result.get("disconnectRejoin", {}).get("rollbackClientRecipeSyncVerified") is True
             and result.get("clientRequestPacketsSentByDriver") == 3
             and result.get("clientRequestResponsesObservedByDriver") == 3
             and result.get("clientOpenCommandsSentByDriver") == 1
             and result.get("clientOpenResponsesObservedByDriver") == 1))
        and screenshots and valid_plan and not missing
        and all(screenshot["scenarioMetadataAvailable"] for screenshot in screenshots)
        and all(screenshot["pngSignatureValid"] and screenshot["matchesCaptureDigest"] for screenshot in screenshots)
        and identity["verifiedAgainstArtifact"]
    )
    reports = []
    for name in (result_name, "capture-index.json"):
        path = run_dir / name
        if path.is_file():
            reports.append(copy_original(path, OUT / "results" / label / name))
    for path in sorted((run_dir / "logs").glob("*.log")):
        reports.append(copy_original(path, OUT / "logs" / label / path.name))
    return {
        "scope": label,
        "stepOutcome": outcome,
        "reportedPass": result.get("passed") if result else None,
        "worldExpected": in_world,
        "worldOpenedReported": result.get("worldOpened") if result else None,
        "testedCode": "packaged production JAR and separate fixture archives; runtime identity must pass",
        "runtimeIdentity": identity,
        "screenshots": screenshots,
        "plannedScenarios": planned_scenarios,
        "validScenarioPlan": valid_plan,
        "scenariosWithoutCapture": missing,
        "visualStageReportedComplete": verified_visual_stage,
        "screenshotStatus": (
            "original captures from a successful visual stage" if verified_visual_stage
            else "original captures retained; stage is incomplete, failed or unverified" if screenshots
            else "none captured; this is not screenshot evidence"
        ),
        "reportsAndLogs": reports,
        "limitations": (
            "Actual generated world and authoritative server views. Original scenes use a direct test bridge; labelled packet/reconnect scenes use real local client payloads and a new integrated server in the same client process. Not proof of remote multiplayer transport, a fresh client process or the separate headless GameTest."
            if in_world else
            "Real client rendering of synthetic fixture views only. No world, server connection or gameplay outcome is proven. Not screenshots of the headless GameTest."
        ),
    }


def import_visual_reuse(validated: dict, current_step_outcome: str) -> dict:
    """Copy only validated prior visual files, preserving their original run."""
    source = copy.deepcopy(validated["source"])
    source["matchedCurrentProductionJar"] = copy.deepcopy(validated["currentProductionJar"])
    prefix = Path("reused-visual") / f"{source['runId']}-attempt-{source['runAttempt']}"
    copied_records = {}

    def import_record(record: dict) -> dict:
        relative = record["path"]
        if relative not in copied_records:
            approved = validated["records"].get(relative)
            if approved is None or approved != record:
                raise ValueError("Unvalidated visual evidence import was rejected")
            copied = copy_original(ROOT / "prior-evidence" / relative, OUT / prefix / relative)
            if copied["sha256"] != record["sha256"] or copied["bytes"] != record["bytes"]:
                raise ValueError("Prior evidence changed after reuse validation")
            merged = copy.deepcopy(record)
            merged.update(copied)
            # Keep the capture's original run-relative path as well as the import path.
            merged["originalPath"] = record.get("originalPath", relative)
            merged["sourceArtifactPath"] = relative
            merged["importedFromPath"] = copied["originalPath"]
            merged["reusedFrom"] = copy.deepcopy(source)
            copied_records[relative] = merged
        return copy.deepcopy(copied_records[relative])

    stage = copy.deepcopy(validated["stage"])
    stage["screenshots"] = [import_record(record) for record in stage["screenshots"]]
    stage["reportsAndLogs"] = [import_record(record) for record in stage["reportsAndLogs"]]
    stage["runtimeIdentity"]["report"] = import_record(stage["runtimeIdentity"]["report"])
    stage["runtimeIdentity"]["reusedFrom"] = copy.deepcopy(source)
    stage["runtimeIdentity"]["validatedAgainstCurrentProductionJar"] = copy.deepcopy(validated["currentProductionJar"])
    launch_path = validated["launchLogPath"]
    if launch_path in validated["records"]:
        stage["reportsAndLogs"].append(import_record(validated["records"][launch_path]))
    stage["reusedFrom"] = source
    stage["currentRunStepOutcome"] = current_step_outcome
    stage["effectiveOutcome"] = "reused"
    stage["screenshotStatus"] = "original captures reused from their successful prior visual stage; identical production JAR verified"
    stage["testedCode"] = "Original production JAR and original fixture archives; production bytes match the current candidate exactly"
    stage["limitations"] += " Reused evidence retains its original fixture, commit and run; it does not claim the current fixture was executed."
    return stage


def unit_reports() -> dict:
    files = []
    counts = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
    parsed = 0
    for path in sorted((ROOT / "build/test-results/test").glob("TEST-*.xml")):
        files.append(copy_original(path, OUT / "results/unit" / path.name))
        try:
            xml = ET.parse(path).getroot()
            suites = [xml] if xml.tag == "testsuite" else list(xml.findall("testsuite"))
            for suite in suites:
                for key in counts:
                    counts[key] += int(suite.get(key, "0"))
            parsed += 1
        except (ValueError, ET.ParseError):
            pass
    for path in sorted((ROOT / "build/reports/tests/test").rglob("*")):
        if path.is_file() and path.suffix in {".html", ".css", ".js"}:
            relative = path.relative_to(ROOT / "build/reports/tests/test")
            files.append(copy_original(path, OUT / "results/unit/html" / relative))
    return {
        "scope": "headless-core-unit-tests",
        "stepOutcome": os.environ.get("EVIDENCE_BUILD_OUTCOME", "unknown"),
        "screenshotStatus": "No screenshot: headless-only checks",
        "screenshots": [],
        "parsedXmlReports": parsed,
        "reportedCounts": counts if parsed else None,
        "reportsAndLogs": files,
    }


def game_test_reports(identity: dict) -> dict:
    files = []
    result = load_json(ROOT / "run-gametest/gametest-results.json")
    expected_stages = [
        "baseline_and_discovery", "invalid_batch_atomicity", "preview_and_permissions",
        "specific_source_and_recipe_disable", "normal_reload_and_fresh_actor_state",
        "first_rollback", "relative_weight_change",
        "second_rollback_inventory_and_permission_revocation",
    ]
    for path in sorted((ROOT / "run-gametest/logs").glob("*.log")):
        files.append(copy_original(path, OUT / "logs/headless-gametest" / path.name))
    for name in ("gametest-results.xml", "gametest-results.json", "gametest-timeout.json", "gametest-thread-dump.txt"):
        path = ROOT / "run-gametest" / name
        if path.is_file():
            files.append(copy_original(path, OUT / "results/headless-gametest" / path.name))
    complete = bool(
        result and result.get("status") == "passed"
        and result.get("scenario") == "actualLootRecipesPermissionsAndRollback"
        and result.get("runtimeKind") == "server-gametest"
        and result.get("executedScenarios") == 1 and result.get("passedScenarios") == 1
        and result.get("failedScenarios") == 0
        and result.get("completedStages") == expected_stages
        and isinstance(result.get("assertionsPassed"), int) and result["assertionsPassed"] > 0
        and len(result.get("passedChecks", [])) == result["assertionsPassed"]
        and identity["verifiedAgainstArtifact"]
    )
    return {
        "scope": "headless-actual-loot-crafting-and-permission-scenario",
        "stepOutcome": os.environ.get("EVIDENCE_GAME_TEST_OUTCOME", "unknown"),
        "screenshotStatus": "No screenshot: GameTest server has no rendered client",
        "screenshots": [],
        "runtimeIdentity": identity,
        "scenarioReportedComplete": complete,
        "reportedResult": result,
        "reportsAndLogs": files,
        "limitations": "FakePlayer requests are not a real network disconnect/reconnect. Separate visual captures do not depict this execution.",
    }


def main() -> None:
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("Evidence collection is configured for the authorized hosted workflow only.")
    if OUT.exists():
        raise SystemExit("Evidence output already exists; refusing to overwrite prior captures.")
    OUT.mkdir()
    commit = os.environ["GITHUB_SHA"]
    repository = os.environ["GITHUB_REPOSITORY"]
    run_id = os.environ["GITHUB_RUN_ID"]
    attempt = os.environ.get("GITHUB_RUN_ATTEMPT", "1")
    run_url = f"{os.environ.get('GITHUB_SERVER_URL', 'https://github.com')}/{repository}/actions/runs/{run_id}"
    name = f"loot-recipe-manager-evidence-{run_id}-attempt-{attempt}"
    outcomes = {
        "compileAndUnit": os.environ.get("EVIDENCE_BUILD_OUTCOME", "unknown"),
        "headlessGameTest": os.environ.get("EVIDENCE_GAME_TEST_OUTCOME", "unknown"),
        "layoutDemo": os.environ.get("EVIDENCE_LAYOUT_OUTCOME", "unknown"),
        "inGameViews": os.environ.get("EVIDENCE_INGAME_OUTCOME", "unknown"),
    }
    candidates = []
    for path in sorted((ROOT / "build/libs").glob("*.jar")):
        if path.name.endswith("-sources.jar"):
            continue
        copied = copy_original(path, OUT / "candidate-jar" / path.name)
        copied["runtimeLinkage"] = "Runtime identity reports compare the loaded archive and class origins with this exact SHA-256 and byte count."
        copied["allConfiguredStepsSuccessful"] = all(value == "success" for value in outcomes.values())
        candidates.append(copied)
    reused_stages = {}
    reuse_errors = []
    for key, flag, loader in (("layoutDemo", "EVIDENCE_LAYOUT_REUSED", load_valid_layout),
                              ("inGameViews", "EVIDENCE_INGAME_REUSED", load_valid_ingame)):
        if os.environ.get(flag) != "true":
            continue
        try:
            if outcomes[key] != "skipped":
                raise ValueError("The current visual step was not skipped")
            validated = loader(ROOT)
            current = validated["currentProductionJar"]
            if (len(candidates) != 1 or candidates[0]["sha256"] != current["sha256"]
                    or candidates[0]["bytes"] != current["bytes"]):
                raise ValueError("Reused visual stage does not match the copied candidate JAR")
            reused_stages[key] = import_visual_reuse(validated, outcomes[key])
        except (ValueError, OSError, KeyError, TypeError, AttributeError):
            reuse_errors.append(f"{key}: reuse was requested but original evidence or same-JAR proof no longer validates")
    reused_layout = reused_stages.get("layoutDemo")
    reused_ingame = reused_stages.get("inGameViews")
    effective_outcomes = dict(outcomes)
    for key in reused_stages:
        effective_outcomes[key] = "reused"
    identities = {
        "headlessGameTest": runtime_identity("run-gametest", "headless-gametest", "server-gametest", candidates),
        "layoutDemo": (reused_layout["runtimeIdentity"] if reused_layout is not None else
                       runtime_identity("run-client-smoke", "layout-demo", "client-layout", candidates)),
        "inGameViews": (reused_ingame["runtimeIdentity"] if reused_ingame is not None else
                        runtime_identity("run-ingame-evidence", "in-game", "client-ingame", candidates)),
    }
    stages = [
        unit_reports(),
        game_test_reports(identities["headlessGameTest"]),
        (reused_layout if reused_layout is not None else
         gather_visual("run-client-smoke", "layout-demo", "client-smoke-result.json", outcomes["layoutDemo"], False,
                       identities["layoutDemo"])),
        (reused_ingame if reused_ingame is not None else
         gather_visual("run-ingame-evidence", "in-game", "ingame-evidence-result.json", outcomes["inGameViews"], True,
                       identities["inGameViews"])),
    ]
    identity_errors = [f"{name}: {error}" for name, proof in identities.items()
                       if effective_outcomes[name] in {"success", "reused"} for error in proof["errors"]]
    identity_errors.extend(reuse_errors)
    if outcomes["headlessGameTest"] == "success" and not stages[1]["scenarioReportedComplete"]:
        identity_errors.append("Headless GameTest: successful step lacks its complete passing scenario report")
    for stage in stages[2:]:
        if stage["stepOutcome"] == "success" and not stage["visualStageReportedComplete"]:
            identity_errors.append(f"{stage['scope']}: successful step lacks complete original capture evidence")
    counts = stages[0]["reportedCounts"]
    if outcomes["compileAndUnit"] == "success" and (
        not counts or counts["tests"] <= counts["skipped"] or counts["failures"] or counts["errors"]
    ):
        identity_errors.append("Core tests: successful step lacks a nonempty passing XML result")
    for candidate in candidates:
        candidate["allRequiredChecksSatisfied"] = all(value in {"success", "reused"}
                                                       for value in effective_outcomes.values())
        candidate["packagedRuntimeVerified"] = all(proof["verifiedAgainstArtifact"] for proof in identities.values())
        candidate["allEvidenceChecksSuccessful"] = (
            candidate["allRequiredChecksSatisfied"] and not identity_errors
            and candidate["packagedRuntimeVerified"]
        )
    for stage in stages:
        if stage.get("reusedFrom"):
            # Imported originals already carry their actual source commit and run.
            continue
        stage["effectiveOutcome"] = stage["stepOutcome"]
        stage["testedCommit"] = commit
        stage["runUrl"] = run_url
        stage["runAttempt"] = attempt
        for screenshot in stage["screenshots"]:
            screenshot["testedCommit"] = commit
            screenshot["runUrl"] = run_url
            screenshot["runAttempt"] = attempt
    launch_logs = []
    for log_name in ("compile.log", "gametest-launch.log", "layout-demo-launch.log", "ingame-launch.log"):
        path = ROOT / "ci-run-logs" / log_name
        if path.is_file():
            launch_logs.append(copy_original(path, OUT / "logs/launch" / log_name))
    manifest = {
        "schemaVersion": 2,
        "artifactName": name,
        "repository": repository,
        "testedCommit": commit,
        "runId": run_id,
        "runAttempt": attempt,
        "runUrl": run_url,
        "runner": "standard GitHub-hosted ubuntu-latest in public repository",
        "stepOutcomes": outcomes,
        "effectiveCheckOutcomes": effective_outcomes,
        "layoutReuse": reused_layout["reusedFrom"] if reused_layout is not None else None,
        "inGameReuse": reused_ingame["reusedFrom"] if reused_ingame is not None else None,
        "layoutReuseDecision": {
            "requestedByWorkflow": os.environ.get("EVIDENCE_LAYOUT_REUSED") == "true",
            "accepted": reused_layout is not None,
            "consideredArtifact": PRIOR_ARTIFACT,
            "consideredRunId": PRIOR_RUN,
            "priorManualVisualReviewAccepted": PRIOR_VISUAL_REVIEW_ACCEPTED,
            "priorVisualReviewBlockReason": None if PRIOR_VISUAL_REVIEW_ACCEPTED else PRIOR_VISUAL_REVIEW_REASON,
        },
        "inGameReuseDecision": {
            "requestedByWorkflow": os.environ.get("EVIDENCE_INGAME_REUSED") == "true",
            "accepted": reused_ingame is not None,
            "consideredArtifact": PRIOR_ARTIFACT,
            "consideredRunId": PRIOR_RUN,
            "priorManualVisualReviewAccepted": PRIOR_INGAME_REVIEW_ACCEPTED,
            "priorVisualReviewBlockReason": None if PRIOR_INGAME_REVIEW_ACCEPTED else PRIOR_INGAME_REVIEW_REASON,
        },
        "evidenceValidationErrors": identity_errors,
        "candidateJars": candidates,
        "stages": stages,
        "launchLogs": launch_logs,
        "privacyScope": "Disposable generated CI content only; no saves, playerdata, pack exports, credentials, caches or raw environment dumps included.",
        "reusePolicy": "Existing evidence keeps its original commit/run/scope. Never relabel a previous capture as a new run or rerun a successful job solely to duplicate evidence.",
    }
    (OUT / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    lines = [
        "# Loot and Recipe Manager — evidence", "",
        f"Artifact: `{name}`", "", f"Tested source commit: `{commit}`", "",
        f"Actions run: {run_url} (attempt {attempt})", "",
        "Minecraft checks are configured to launch the production JAR plus separate fixture JARs. Each runtime proof must match the delivered production archive's SHA-256 and byte count and verify class origins. Identity alone does not establish a passing scenario; inspect each step and its reports below.", "",
        "## Check scope", "",
        "Raw step outcomes describe this run. Each reused visual check retains its original execution outcome, source commit, fixture and run below; its production JAR must match the current candidate byte-for-byte.", "",
        "| Check | Current step | Effective check | Evidence run | Screenshot scope |", "| --- | --- | --- | --- | --- |",
    ]
    for stage in stages:
        current_outcome = stage.get("currentRunStepOutcome", stage["stepOutcome"])
        lines.append(f"| {stage['scope']} | {current_outcome} | {stage['effectiveOutcome']} | {stage['runUrl']} | {stage['screenshotStatus']} |")
    lines.extend(["", "## Original captures", "", "| Scenario | Original PNG | Scope | Tested commit / run | SHA-256 |", "| --- | --- | --- | --- | --- |"])
    screenshot_count = 0
    for stage in stages:
        for screenshot in stage["screenshots"]:
            screenshot_count += 1
            lines.append(f"| {screenshot['scenarioId']} | [{Path(screenshot['path']).name}]({screenshot['path']}) | {screenshot['scope']} | `{screenshot['testedCommit']}` / {screenshot['runUrl']} | `{screenshot['sha256']}` |")
    if not screenshot_count:
        lines.append("| None captured | — | No screenshot evidence exists in this run | — | — |")
    lines.extend(["", "All PNGs are original files copied without cropping, annotations or other image edits. See manifest.json for byte counts, scenario metadata, report paths, exact source/run linkage and candidate JAR hashes.", "",
                  "Headless unit/GameTest results have no screenshots. Client layout demos are synthetic fixture rendering. In-game captures come from a separate disposable-world run and do not prove the headless execution or remote multiplayer transport.", ""])
    (OUT / "README.md").write_text("\n".join(lines), encoding="utf-8")
    sha_lines = []
    for path in sorted(OUT.rglob("*")):
        if path.is_file():
            sha_lines.append(f"{digest(path)}  {path.relative_to(OUT).as_posix()}")
    (OUT / "SHA256SUMS.txt").write_text("\n".join(sha_lines) + "\n", encoding="utf-8")
    summary_path = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary_path:
        with Path(summary_path).open("a", encoding="utf-8") as summary:
            summary.write(f"## Evidence bundle\n\nArtifact: `{name}`\n\nSource: `{commit}`\n\nRun: {run_url}\n\nOriginal PNGs: {screenshot_count}. Headless checks have no screenshots. Separate visual runs retain their actual scope.\n")
            for reused_stage in reused_stages.values():
                original = reused_stage["reusedFrom"]
                summary.write(f"\n{len(reused_stage['screenshots'])} original {reused_stage['scope']} PNGs were reused from {original['runUrl']} (attempt {original['runAttempt']}, commit `{original['testedCommit']}`), after exact production-JAR hash and byte-count validation. That current visual execution was skipped.\n")
    print(json.dumps({"artifactName": name, "testedCommit": commit, "originalPngs": screenshot_count, "runUrl": run_url}))
    if identity_errors:
        raise SystemExit("Evidence validation failed: " + "; ".join(identity_errors))


if __name__ == "__main__":
    main()
