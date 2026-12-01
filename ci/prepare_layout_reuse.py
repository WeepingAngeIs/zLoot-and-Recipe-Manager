#!/usr/bin/env python3
"""Validate one prior hosted layout run for optional same-binary evidence reuse.

This helper never launches Minecraft. An unusable prior artifact produces
reuse=false so the workflow can run its normal layout check. The collector calls
the same validator again before copying any original evidence.
"""
from __future__ import annotations

import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re


ROOT = Path(__file__).resolve().parents[1]
PRIOR_RUN = "46571281774"
PRIOR_ATTEMPT = "1"
PRIOR_ARTIFACT = f"loot-recipe-manager-evidence-{PRIOR_RUN}-attempt-{PRIOR_ATTEMPT}"
# This run passed automated geometry checks, but review of its actual captures
# found dark/low-contrast editor text. Never treat it as accepted visual evidence,
# even if its production archive matches. Only a separately reviewed source may
# replace these pinned values and be marked accepted in a later source change.
PRIOR_VISUAL_REVIEW_ACCEPTED = False
PRIOR_VISUAL_REVIEW_REASON = (
    "Prior run 46571281774 passed automated geometry checks but failed visual review "
    "because editor text was dark/low-contrast; execute the corrected layout check"
)
REPOSITORY = "WeepingAngeIs/zLoot-and-Recipe-Manager"
SCENARIOS = [
    "sources-top-320x240", "sources-bottom-320x240",
    "preview-top-320x240", "preview-bottom-320x240", "preview-top-640x360",
    "pool-top-640x360", "readonly-bottom-640x360",
]
LAYOUT_SCOPE = "synthetic-client-layout-demo-no-world"
REPORT_NAMES = {"client-smoke-result.json", "capture-index.json", "runtime-identity.json"}


class LayoutReuseError(ValueError):
    """The prior evidence cannot safely replace a new layout execution."""


def require(condition: bool, message: str) -> None:
    if not condition:
        raise LayoutReuseError(message)


def digest(path: Path) -> str:
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def regular_file(base: Path, relative: str) -> Path:
    require(isinstance(relative, str) and "\\" not in relative, "Invalid artifact path")
    parts = PurePosixPath(relative)
    require(not parts.is_absolute() and parts.as_posix() == relative
            and all(part not in {".", "..", ""} for part in parts.parts), "Unsafe artifact path")
    require(base.is_dir() and not base.is_symlink(), "Evidence directory is unavailable or a symlink")
    path = base
    for part in parts.parts:
        path = path / part
        require(not path.is_symlink(), "Evidence path contains a symlink")
    require(path.is_file() and path.resolve().is_relative_to(base.resolve()),
            "Evidence file is missing or outside its allowed directory")
    return path


def json_object(path: Path) -> dict:
    require(path.stat().st_size <= 4 * 1024 * 1024, "Evidence JSON exceeds its size limit")
    data = json.loads(path.read_text(encoding="utf-8"))
    require(isinstance(data, dict), "Evidence JSON must be an object")
    return data


def archive_identity(value: object) -> dict:
    require(isinstance(value, dict), "Missing archive identity")
    name = value.get("file")
    require(isinstance(name, str) and PurePosixPath(name).name == name
            and "\\" not in name and name.endswith(".jar"), "Invalid archive identity filename")
    require(isinstance(value.get("sha256"), str)
            and re.fullmatch(r"[0-9a-f]{64}", value["sha256"]) is not None,
            "Invalid archive identity SHA-256")
    require(type(value.get("bytes")) is int and value["bytes"] > 0, "Invalid archive byte count")
    return {key: value[key] for key in ("file", "sha256", "bytes")}


def checked_record(prior: Path, record: object, allowed_path: str) -> tuple[Path, dict]:
    require(isinstance(record, dict) and record.get("path") == allowed_path,
            "Evidence record has an unexpected path")
    require(type(record.get("bytes")) is int and record["bytes"] >= 0,
            "Evidence record has an invalid byte count")
    require(isinstance(record.get("sha256"), str)
            and re.fullmatch(r"[0-9a-f]{64}", record["sha256"]) is not None,
            "Evidence record has an invalid SHA-256")
    path = regular_file(prior, allowed_path)
    require(path.stat().st_size == record["bytes"] and digest(path) == record["sha256"],
            "Prior evidence bytes do not match their original manifest")
    return path, record


def scenario_map(document: dict) -> dict[str, dict]:
    require(document.get("plannedScenarios") == SCENARIOS, "Prior layout scenario plan differs")
    entries = document.get("scenarios")
    require(isinstance(entries, list) and len(entries) == len(SCENARIOS),
            "Prior layout does not contain all seven scenario records")
    result = {}
    for entry in entries:
        require(isinstance(entry, dict), "Invalid layout scenario metadata")
        name = entry.get("scenarioId")
        require(name in SCENARIOS and name not in result, "Unexpected or duplicate layout scenario")
        require(entry.get("screenshot") == name + ".png" and entry.get("scope") == LAYOUT_SCOPE,
                "Layout scenario filename or scope differs")
        result[name] = entry
    return result


def load_valid_layout(root: Path = ROOT) -> dict:
    """Return validated original records; only the caller performs any copying."""
    require(PRIOR_VISUAL_REVIEW_ACCEPTED, PRIOR_VISUAL_REVIEW_REASON)
    prior = root / "prior-evidence"
    manifest_path = regular_file(prior, "manifest.json")
    manifest = json_object(manifest_path)
    repository = os.environ.get("GITHUB_REPOSITORY", REPOSITORY)
    require(repository.casefold() == REPOSITORY.casefold(), "Reuse is restricted to the supplied repository")
    source_repository = manifest.get("repository")
    require(isinstance(source_repository, str) and source_repository.casefold() == repository.casefold(),
            "Prior evidence belongs to another repository")
    run_url = f"https://github.com/{source_repository}/actions/runs/{PRIOR_RUN}"
    require(manifest.get("schemaVersion") == 2 and manifest.get("artifactName") == PRIOR_ARTIFACT
            and manifest.get("runId") == PRIOR_RUN and manifest.get("runAttempt") == PRIOR_ATTEMPT
            and manifest.get("runUrl") == run_url, "Prior artifact/run identity differs")
    commit = manifest.get("testedCommit")
    require(isinstance(commit, str) and re.fullmatch(r"[0-9a-f]{40}", commit) is not None,
            "Prior tested commit is invalid")
    require(manifest.get("stepOutcomes", {}).get("layoutDemo") == "success",
            "The prior layout execution did not succeed")

    candidates = manifest.get("candidateJars")
    require(isinstance(candidates, list) and len(candidates) == 1, "Prior production JAR is ambiguous")
    candidate = candidates[0]
    require(isinstance(candidate, dict) and isinstance(candidate.get("path"), str), "Invalid prior JAR record")
    candidate_path = PurePosixPath(candidate["path"])
    require(len(candidate_path.parts) == 2 and candidate_path.parts[0] == "candidate-jar"
            and candidate_path.name.endswith(".jar") and not candidate_path.name.endswith("-sources.jar"),
            "Prior production JAR path is not allowed")
    old_jar, _ = checked_record(prior, candidate, candidate_path.as_posix())
    production = archive_identity({"file": old_jar.name, "sha256": candidate["sha256"], "bytes": candidate["bytes"]})
    current_jars = sorted(path for path in (root / "build/libs").glob("*.jar")
                          if not path.name.endswith("-sources.jar"))
    require(len(current_jars) == 1, "Exactly one current production JAR is required")
    current_jar = regular_file(root, current_jars[0].relative_to(root).as_posix())
    current = {"file": current_jar.name, "sha256": digest(current_jar), "bytes": current_jar.stat().st_size}
    require(current["sha256"] == production["sha256"] and current["bytes"] == production["bytes"],
            "Production JAR changed; a new layout execution is required")

    stages = manifest.get("stages")
    require(isinstance(stages, list), "Prior evidence stages are missing")
    layouts = [stage for stage in stages if isinstance(stage, dict) and stage.get("scope") == "layout-demo"]
    require(len(layouts) == 1, "Prior layout stage is ambiguous")
    stage = layouts[0]
    require(stage.get("stepOutcome") == "success" and stage.get("reportedPass") is True
            and stage.get("visualStageReportedComplete") is True and stage.get("validScenarioPlan") is True
            and stage.get("worldExpected") is False and stage.get("worldOpenedReported") is False
            and stage.get("scenariosWithoutCapture") == [] and stage.get("plannedScenarios") == SCENARIOS,
            "Prior layout stage lacks complete successful no-world evidence")
    for key, expected in {"testedCommit": commit, "runUrl": run_url, "runAttempt": PRIOR_ATTEMPT}.items():
        require(stage.get(key) == expected, "Prior layout provenance differs from its original run")
    require(not stage.get("reusedFrom"), "Expected a directly executed original layout stage")

    records = {}
    proof = stage.get("runtimeIdentity")
    require(isinstance(proof, dict) and proof.get("verifiedAgainstArtifact") is True
            and proof.get("expectedRuntimeKind") == "client-layout" and proof.get("errors") == [],
            "Prior layout runtime proof did not pass")
    proof_path = "results/layout-demo/runtime-identity.json"
    path, record = checked_record(prior, proof.get("report"), proof_path)
    records[proof_path] = record
    identity = json_object(path)
    for key, expected in {"status": "passed", "runtimeKind": "client-layout", "minecraft": "1.21.1",
                          "neoforge": "21.1.249", "javaFeature": 21, "sourceCommit": commit,
                          "workflowRun": PRIOR_RUN}.items():
        require(identity.get(key) == expected, "Original layout runtime identity differs")
    require(archive_identity(identity.get("productionJar")) == production
            and archive_identity(proof.get("productionJar")) == production,
            "Original runtime did not prove the matching production JAR")
    fixture = archive_identity(identity.get("fixtureJar"))
    smoke = archive_identity(identity.get("clientFixtureJar"))
    expected_origins = {
        "dev.anya.lootrecipe.ManagerService": production["file"],
        "dev.anya.lootrecipe.RuntimeHooks": production["file"],
        "dev.anya.lootrecipe.core.RuleEngine": production["file"],
        "dev.anya.lootrecipe.gametest.RuntimeIdentityProbe": fixture["file"],
        "dev.anya.lootrecipe.gametest.ManagerTestMod": fixture["file"],
        "dev.anya.lootrecipe.smoke.ClientSmokeMod": smoke["file"],
    }
    origins = identity.get("classOrigins")
    require(isinstance(origins, list), "Original class-origin proof is missing")
    for name, archive in expected_origins.items():
        matches = [entry for entry in origins if isinstance(entry, dict) and entry.get("class") == name]
        require(len(matches) == 1 and matches[0].get("archive") == archive
                and matches[0].get("codeSourceMatchesJar") is True
                and matches[0].get("resourceBytesMatchJar") is True,
                "Original layout class-origin proof is incomplete")

    reports = stage.get("reportsAndLogs")
    require(isinstance(reports, list), "Original layout reports are missing")
    for record in reports:
        require(isinstance(record, dict) and isinstance(record.get("path"), str), "Invalid layout report record")
        relative = PurePosixPath(record["path"])
        allowed = (len(relative.parts) == 3 and relative.parts[:2] == ("results", "layout-demo")
                   and relative.name in REPORT_NAMES)
        allowed = allowed or (len(relative.parts) == 3 and relative.parts[:2] == ("logs", "layout-demo")
                              and relative.name.endswith(".log"))
        require(allowed and record["path"] not in records, "Unexpected or duplicate layout report path")
        _, records[record["path"]] = checked_record(prior, record, record["path"])
    result_name = "results/layout-demo/client-smoke-result.json"
    index_name = "results/layout-demo/capture-index.json"
    require(result_name in records and index_name in records, "Required original layout reports are missing")
    result = json_object(regular_file(prior, result_name))
    index = json_object(regular_file(prior, index_name))
    require(result.get("passed") is True and result.get("worldOpened") is False
            and result.get("serverConnected") is False and result.get("networkActionsInvoked") == 0
            and result.get("scope") == LAYOUT_SCOPE and result.get("lateResponseIgnored") is True,
            "Original layout result is not a passing isolated rendering check")
    require(result.get("originalScreenshotTextContrastChecked") is True,
            "Original layout lacks screenshot text-contrast verification")
    require(index.get("fixtureOnly") is True and index.get("worldOpened") is False,
            "Original capture index has the wrong scope")
    result_scenarios = scenario_map(result)
    require(all(entry.get("pixelContrast", {}).get("passed") is True for entry in result_scenarios.values()),
            "Original layout has missing or failed screenshot contrast checks")
    require(scenario_map(index) == result_scenarios, "Original capture index and result disagree")
    screenshots = stage.get("screenshots")
    require(isinstance(screenshots, list) and len(screenshots) == len(SCENARIOS),
            "Original layout does not contain seven PNGs")
    seen = set()
    for record in screenshots:
        require(isinstance(record, dict), "Invalid original screenshot record")
        name = record.get("scenarioId")
        require(name in SCENARIOS and name not in seen, "Unexpected or duplicate screenshot")
        seen.add(name)
        relative = f"screenshots/layout-demo/{name}.png"
        path, records[relative] = checked_record(prior, record, relative)
        with path.open("rb") as stream:
            require(path.stat().st_size > 8 and stream.read(8) == b"\x89PNG\r\n\x1a\n",
                    "Original capture is not a nonempty PNG")
        require(record.get("scope") == LAYOUT_SCOPE and record.get("packagedRuntimeVerified") is True
                and record.get("pngSignatureValid") is True and record.get("matchesCaptureDigest") is True
                and record.get("scenarioMetadataAvailable") is True
                and record.get("scenarioDetails") == result_scenarios[name]
                and result_scenarios[name].get("sha256") == record["sha256"]
                and archive_identity(record.get("productionJar")) == production,
                "Original screenshot metadata or runtime linkage differs")
        for key, expected in {"testedCommit": commit, "runUrl": run_url, "runAttempt": PRIOR_ATTEMPT}.items():
            require(record.get(key) == expected, "Original capture provenance differs")
    launch_path = "logs/launch/layout-demo-launch.log"
    launch_logs = manifest.get("launchLogs", [])
    require(isinstance(launch_logs, list), "Invalid original launch-log list")
    layout_launch_logs = [entry for entry in launch_logs
                         if isinstance(entry, dict) and entry.get("path") == launch_path]
    require(len(layout_launch_logs) <= 1, "Original layout launch log is ambiguous")
    if layout_launch_logs:
        _, records[launch_path] = checked_record(prior, layout_launch_logs[0], launch_path)

    return {
        "stage": stage, "records": records, "currentProductionJar": current,
        "source": {"artifactName": PRIOR_ARTIFACT, "repository": source_repository,
                   "runId": PRIOR_RUN, "runAttempt": PRIOR_ATTEMPT, "runUrl": run_url,
                   "testedCommit": commit, "manifestSha256": digest(manifest_path),
                   "manualVisualReviewAccepted": PRIOR_VISUAL_REVIEW_ACCEPTED,
                   "productionJar": production},
    }


def main() -> None:
    reuse = False
    reason = ("Prior layout evidence is unavailable or invalid; execute the normal layout check"
              if PRIOR_VISUAL_REVIEW_ACCEPTED else PRIOR_VISUAL_REVIEW_REASON)
    result = None
    try:
        require(os.environ.get("GITHUB_ACTIONS") == "true", "Reuse preparation is hosted-workflow-only")
        result = load_valid_layout()
        reuse = True
        reason = "Validated all seven original layout captures and an identical production JAR"
    except (ValueError, OSError, KeyError, TypeError, AttributeError):
        # A missing download, malformed artifact or changed JAR is a normal fallback.
        # Do not echo artifact-controlled text or paths into the Actions command file.
        pass
    output = {"reuse": reuse, "reason": reason}
    if result is not None:
        output["reusedFrom"] = result["source"]
    if os.environ.get("GITHUB_OUTPUT"):
        with Path(os.environ["GITHUB_OUTPUT"]).open("a", encoding="utf-8") as stream:
            stream.write(f"reuse={'true' if reuse else 'false'}\n")
    print(json.dumps(output))


if __name__ == "__main__":
    main()
