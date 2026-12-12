"""Drive the installed workspace and verify its bank run in a real browser."""

import argparse
import json
from pathlib import Path
import subprocess
import sys
import time

from playwright.sync_api import sync_playwright


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--distribution", type=Path, required=True)
    parser.add_argument("--install-dir", type=Path, required=True)
    args = parser.parse_args()
    command = [sys.executable, str(args.distribution / "releasegate.py"), "serve",
               "--install-dir", str(args.install_dir), "--port", "0"]
    process = subprocess.Popen(command, stdout=subprocess.PIPE, text=True)
    try:
        line = process.stdout.readline()
        address = line.strip().rsplit(" ", 1)[-1]
        if not address.startswith("http://127.0.0.1:"):
            raise ValueError(f"Workspace did not start: {line}")
        with sync_playwright() as playwright:
            browser = playwright.chromium.launch()
            page = browser.new_page(viewport={"width": 1366, "height": 768})
            assert page.goto(address).ok
            page.get_by_label("Profile").select_option("incidentlab")
            page.get_by_role("button", name="Run", exact=True).click()
            deadline = time.monotonic() + 2700
            locator = page.get_by_role("link", name="Open report").first
            while not locator.count():
                if time.monotonic() > deadline:
                    raise TimeoutError("Workspace did not retain an acceptance report")
                page.wait_for_timeout(2000)
            locator.click()
            assert "PASSED" in page.locator("body").inner_text()
            page.get_by_role("link", name="Run record").click()
            result = json.loads(page.locator("body").inner_text())
            assert result["results"]["comparisons"] == 26
            assert result["results"]["reduction"]["freshReplay"] is True
            results = list((args.install_dir / "runs").glob("*/result"))
            assert len(results) == 1
            subprocess.run([sys.executable, str(args.distribution / "releasegate.py"), "verify",
                            "--bundle", str(results[0])], check=True, timeout=30)
    finally:
        process.terminate()
        process.wait(timeout=15)


if __name__ == "__main__":
    main()
