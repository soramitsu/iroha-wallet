#!/usr/bin/env python3.12
"""Build the Debug NoritoBridge for this Mac from iroha/.

IrohaSwift accepts a single-architecture macOS bridge only as its "local-unit"
artifact, so this runs the same guarded build, packaging and verification steps
as iroha/scripts/test_swift_local.py and stops before that script's test suite.
The artifact is Debug-only by the SDK's own rules. Release builds need the
reviewed XCFramework described in iroha/IrohaSwift/README.md.

Prints the artifact directory, which scripts/with-macos-bridge.sh selects.
"""
import os
from pathlib import Path
import shutil
import sys

ROOT = Path(__file__).resolve().parents[1] / "iroha"
sys.path.insert(0, str(ROOT / "scripts"))
sys.dont_write_bytecode = True

import norito_bridge_local_unit as unit  # noqa: E402
import test_swift_local as local  # noqa: E402


def main() -> int:
    commit = (ROOT.parent / "IROHA_COMMIT").read_text().strip()
    qualification = ROOT / "target/qualification"
    for directory in (ROOT / "target", qualification):
        directory.mkdir(mode=0o700, exist_ok=True)
    run = qualification / f"iroha-wallet-macos-{commit[:12]}"
    artifact = run / "artifact"
    if (artifact / "NoritoBridge.xcframework").is_dir():
        print(artifact)
        return 0
    if run.exists():
        # Only this script writes here, and an incomplete run cannot be resumed.
        shutil.rmtree(run)
    run.mkdir(mode=0o700)
    temporary = run / "temporary"
    temporary.mkdir(mode=0o700)
    environment = os.environ.copy()
    # The guarded build takes its job count as an option and refuses this variable.
    jobs = environment.pop("CARGO_BUILD_JOBS", "3")
    config = local.selected_tools(environment)
    config_path = run / "native-tools.json"
    unit.save(config_path, config)
    environment.update(
        DEVELOPER_DIR=config["developer_dir"],
        SDKROOT=config["sdk"],
        MACOSX_DEPLOYMENT_TARGET=config["deployment_target"],
        TMPDIR=str(temporary),
        PYTHONDONTWRITEBYTECODE="1",
    )
    capture = run / "capture"
    python = config["python"]

    def step(name: str, command: list[str]) -> None:
        local.run_step(command, root=ROOT, environment=environment, log=run / f"{name}.log")

    step("native-build", [
        python, "-E", "-s", "-B", str(ROOT / "scripts/build_native_sdk_host_guarded.py"),
        "--root", str(ROOT), "--output", str(capture),
        "--target-dir", str(ROOT / "target/native-sdk-host-local"),
        "--jobs", jobs,
    ])
    producer = [python, "-I", "-S", "-B", str(ROOT / "scripts/norito_bridge_local_unit.py")]
    step("native-package", [
        *producer, "produce", "--root", str(ROOT), "--pins", str(capture / "pins.json"),
        "--output", str(artifact), "--config", str(config_path),
        "--acknowledge-local-unit-recipe",
    ])
    step("verify", [
        *producer, "verify", "--root", str(ROOT), "--output", str(artifact),
        "--producer-sha256", unit.digest(artifact / "producer-record.json"),
    ])
    print(artifact)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
