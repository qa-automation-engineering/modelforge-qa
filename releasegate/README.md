# ReleaseGate

Verify changes to a distributed backend with baseline/candidate execution, business rules and a
confirmed performance budget. The owned acceptance profiles use IncidentLab and OrderFlow.

## Requirements

Linux or Windows with WSL2, Java 21 on PATH, Python 3.12+, Git, Maven, a working Docker Engine
and Compose v2. The first run downloads pinned public artifacts and images. Run one profile at a
time. The two-stack OrderFlow comparison is intended for a Docker-capable machine with sufficient
memory or a GitHub-hosted Linux runner.

## Set up and launch

From this directory:

```sh
python3 bootstrap.py --install-dir ./local
python3 releasegate.py serve --install-dir ./local
```

Open the loopback address printed by the command. Select a profile and open its report from Run
history. All evidence is kept in the installation's runs directory. To rerun, use the same profile
again. ReleaseGate allocates fresh owned resources and keeps a separate record.

## CLI

```sh
python3 releasegate.py run --install-dir ./local --profile all --out ./acceptance
python3 releasegate.py verify --bundle ./acceptance
```

Use a new output directory for each run. The same command accepts individual profiles
`incidentlab`, `orderflow` and `loadtrace`. The aggregate report links to the original profile reports.

## Verification views

- IncidentLab runs 26 comparisons, including clean controls and known defects. It independently
  verifies raw PostgreSQL, Kafka and HTTP facts and checks a fresh reduced replay.
- OrderFlow runs controls against two independently provisioned application stacks. The known
  control changes the reported refundable balance. Ledger rows and correlated Kafka events
  are collected separately from HTTP.
- LoadTrace checks the real order-list route, applies a controlled delay to a lab adapter, and
  confirms the latency breach on a fresh pair. It reports this delay as an acceptance control.

An acceptance profile can pass when it correctly blocks a deliberately defective candidate.
An incomplete run is reported separately from a confirmed defect.
