$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
kubectl apply -f "$root\infrastructure\kubernetes\namespaces-and-storage.yaml"
kubectl apply -f "$root\infrastructure\istio\banking-mesh-policies.yaml"
kubectl apply -f "$root\infrastructure\istio\poc2-to-poc6-mesh.yaml"

1..6 | ForEach-Object {
  $n = $_
  helm upgrade --install "poc$n-service" "$root\infrastructure\helm\banking-service" `
    -f "$root\infrastructure\helm\banking-service\values-poc$n.yaml" `
    --namespace "poc-$n" --create-namespace
}
