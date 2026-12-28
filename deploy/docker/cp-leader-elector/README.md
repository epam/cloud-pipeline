# cp-leader-elector

The sidecar that elects which replica of a platform service runs the work that must not run twice.
It is deployed next to `cp-api-srv`, where `ScheduledTasksSynchronizationAspect` and
`AutoscaleManager` ask it who the leader is.

Two Python processes on Rocky Linux 9 and Python 3.12: `election.py` holds the election, and
`endpoint.py` serves its result. Both are started by `init`, which sends their output to
`/elector/elector.log` and `/elector/endpoint.log` rather than to the container's stdout, so
`kubectl logs` shows nothing and those files are where to look. `init` exits when either of them
does, so Kubernetes restarts the container instead of leaving half of the sidecar running.

## How it elects

The election is held on the service's own Deployment, which every replica can see. Two labels on it
hold the result:

| Label | Holds |
|---|---|
| `<service>/service-leader` | the name of the leader pod |
| `<service>/service-leader-election-time` | when it was elected, in epoch seconds |

`election.py` runs a round every `HA_ELECTION_PERIOD_SEC`: it keeps the recorded leader when that is
another pod, that pod is Ready, and the vote is younger than `HA_VOTE_EXPIRATION_PERIOD_SEC`;
otherwise it records itself. A leader recorded without its election time is replaced as well.

`endpoint.py` answers `GET /` on port **4040** with `{"name": "<leader pod>"}`. It reads only the
leader name label, never the election time, so it ignores `HA_VOTE_EXPIRATION_PERIOD_SEC` and
re-elects only when the recorded leader is gone or not Ready. The two processes are therefore
independent: a stuck election round still leaves the endpoint answering, having lost only the
takeover an expired vote would have caused.

`KubernetesManager.isMasterHost()` treats an unanswered endpoint as "this host is the leader", so
every replica runs everything when the sidecar is down. That is deliberate — a single-replica
install works without an elector at all — but it means a failure here is silent.

## Configuration

| Variable | Default | What it does |
|---|---|---|
| `HA_ELECTION_SERVICE_NAME` | required | the Deployment to hold the election on |
| `HA_ELECTION_PERIOD_SEC` | required | seconds between rounds |
| `HA_VOTE_EXPIRATION_PERIOD_SEC` | required | how long a vote stays valid |
| `HA_ELECTION_SET_SELF_LABELS` | `False` | also label each pod `<service>/service-leader-type: leader\|common` |
| `CP_KUBE_NAMESPACE` | `default` | the namespace of the Deployment and the pods |
| `HOSTNAME` | set by Kubernetes | the name of the pod the sidecar runs in |

The service account needs `get` and `patch` on the Deployment, and `get` and `list` on the pods of
the namespace, plus `patch` on them when `HA_ELECTION_SET_SELF_LABELS` is on. The write verb is
`patch` rather than `update`: the client writes a label back with an HTTP PATCH, never a PUT.

## Tests

```bash
pip install -r requirements.txt pytest
python -m pytest tests
```

They stub the Kubernetes calls, so they need no cluster. `tests/test_contract.py` checks what the
elector needs from the client library itself, so going back to the abandoned `pykube` distribution
fails there rather than on a cluster.

The pull request checks run them on a Python 3.12 of their own, not on the one in the image, and no
check builds the image: a change to the base or to the Python distribution it unpacks is only
exercised by the distribution build. Build it by hand when touching either.
