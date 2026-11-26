# Synchronisation (variante `sync`, phase 7)

Désactivée par défaut. L'agent l'active dans **Paramètres → Synchronisation** en saisissant une adresse `https://…` (et, si le serveur l'exige, une clé d'accès). La variante `offline` ne contient **aucun** code de synchronisation ni permission réseau.

## Ce qui est envoyé

Uniquement les mesures (jamais de photo, jamais le code ménage), par lots de 50 (`MeasurementConfig.Sync.batchSize`), dès qu'un réseau est disponible, après chaque nouvelle mesure ou saisie au ruban, et sinon toutes les 6 h.

```
POST <adresse configurée>
Content-Type: application/json; charset=utf-8
Authorization: Bearer <clé>            (si une clé est saisie)

{
  "format": "muac-scan-sync/1",
  "device_id": "<identifiant aléatoire de l'installation>",
  "app_version": "0.1.0",
  "measurements": [
    {"id": "…", "timestamp_ms": 1795000000000, "age_months": 24, "sex": "F",
     "muac_raw_mm": 123.4, "muac_mm": 124.0, "uncertainty_mm": 2.3,
     "class": "MAM", "color": "YELLOW", "tape_check": true, "oedema": "NO",
     "mode": "ARCORE", "model": "ELLIPSE", "keyframes": 10, "coverage_deg": 74.6,
     "fit_residual_mm": 0.87, "compute_ms": 2100, "tape_muac_mm": 123.0, "app_version": "0.1.0"}
  ]
}
```

## Contrat du serveur

- Répondre **2xx uniquement après avoir enregistré** le lot : le téléphone marque alors ces mesures « synchronisées ».
- `id` est unique : le même `id` peut être renvoyé (nouvel essai, ou mesure au ruban ajoutée ensuite) → **mettre à jour**, ne pas dupliquer.
- 5xx, 408, 429 ou absence de réseau → nouvel essai plus tard (attente exponentielle à partir de 60 s). Autre 4xx (ex. 401 clé invalide) → arrêt jusqu'à la prochaine mesure.
- Certificat TLS valide signé par une autorité reconnue par Android (pas de certificat auto-signé, pas de HTTP).
