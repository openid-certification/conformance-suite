# Conformance suite Helm chart

## Network access

The chart installs two Kubernetes NetworkPolicy objects by default. To
reach private test endpoints, pass `--set networkPolicy.enabled=false`
when installing or upgrading the chart. That removes both.

The suite policy selects the suite pods for one deployment track.

- Inbound: TCP to the suite's port from the ingress controller pods only,
  so the proxy headers the suite trusts (`X-Ssl-Cert`, `X-Forwarded-*`)
  always come from the controller.
- Outbound: public destinations on arbitrary ports, the suite's MongoDB
  pods in the same namespace on TCP 27017, cluster DNS, and the ingress
  controller pods on TCP 80 and 443.

The MongoDB policy selects the release's MongoDB pods. It allows TCP 27017
from any pod in the same namespace and no outbound connections. A job
that needs the database, such as a cleaner CronJob, must run in the same
namespace.

Commands run inside the MongoDB pod have no network access either. Run
`mongosh` there with `--quiet`: without it `mongosh` checks for updates on
startup and waits about 20 seconds for a lookup that cannot succeed. The
chart's liveness probe is set to do so.

Two rules use Kubernetes NetworkPolicy peer lists. Each list replaces the
defaults. Set it to `[]` to omit the rules that use it.

- `networkPolicy.dnsPeers` allows UDP and TCP 53 to kube-dns in kube-system.
  If you use [GKE NodeLocal DNSCache](https://docs.cloud.google.com/kubernetes-engine/docs/how-to/nodelocal-dns-cache#network-policy)
  with neither Cloud DNS nor Dataplane V2, include an `ipBlock` peer with the
  `kube-dns` Service's ClusterIP as a `/32`. Get the address with
  `kubectl get svc -n kube-system kube-dns -o jsonpath='{.spec.clusterIP}'`.

- `networkPolicy.ingressPeers` selects the nginx controller pods, for both
  directions. Calls to the suite's public and mTLS hosts can be translated
  to a controller pod IP before policy evaluation. Match the controller
  Service's namespace and pod labels in the same peer. The outbound rule
  allows access to all virtual hosts on that controller. With an empty list
  nothing can reach the suite.

## Deploy check

The GitLab deploy job runs `check_network_policy` after every install or
upgrade and fails if the cluster is not enforcing the policies, or if they
break MongoDB's liveness probe. It prints each result:

- suite to its MongoDB: must connect
- suite to the cluster API's service address: must be blocked
- MongoDB to itself: must connect
- MongoDB to the cluster API: must be blocked
- MongoDB's liveness probe command, run in the pod: must pass within its
  timeout

On GKE with Calico, a node pool resize reuses the existing node template.
After enabling network policy enforcement, recreate the nodes with a node
pool upgrade (to the same version if necessary) and confirm
`kubectl get ds -n kube-system calico-node` shows one ready pod per node.

## Rollout checks

1. Confirm the cluster enforces [Kubernetes NetworkPolicy](https://kubernetes.io/docs/concepts/services-networking/network-policies/).
   On [GKE](https://cloud.google.com/kubernetes-engine/docs/how-to/network-policy),
   check for Dataplane V2 or enabled network policy enforcement on the nodes.
   If the node pools use Workload Identity Federation for GKE, allow the
   [required metadata server traffic](https://docs.cloud.google.com/kubernetes-engine/docs/how-to/network-policy#network-policy-and-workload-identity)
   for that dataplane before rollout.
   Other policies selecting the same pods can add allowed destinations.
2. On a review app, confirm DNS resolution and access to both suite hosts
   from the suite pod. Check the client, VP/VCI, federation and SSF jobs,
   run a test against a public implementation and retrieve its saved log.
3. Use a service in another namespace as a negative control. Confirm a
   pod without a policy can reach it and the suite pod cannot, and that a
   pod in another namespace cannot reach the suite's MongoDB. Check both
   IP families on dual-stack clusters. The deploy check covers one blocked
   destination per pod, not these.
4. Repeat on staging before promoting the change to demo or production.
   Verify the DNS and ingress selectors and enforcement on each cluster.

Standard NetworkPolicy does not cover traffic between a pod and its own
node, which is how liveness and readiness probes still arrive. Verify
cloud metadata isolation separately with the provider's controls.
