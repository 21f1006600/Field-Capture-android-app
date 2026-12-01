# FieldCapture - Preliminary Evaluation Report

## 1. Objective

Evaluate wearable integration, camera capture, image quality assessment, voice commands, multimodal extraction and inspection storage.

## 2. Testing Environment

- Platform: Native Android, Kotlin and Jetpack Compose
- Device: Physical Android phone
- Wearable simulation: Meta Mock Device Kit
- SDK: Meta DAT 1.0.0
- Observed frame resolution: 480 x 640
- Backend: FastAPI
- AI model: Gemini 2.5 Flash
- Storage: SQLite

## 3. Functional Testing

| Test | Result |
|---|---|
| Mock glasses pairing | Pass |
| Camera session initiation | Pass |
| Live camera preview | Pass |
| Native photo capture | Pass |
| Image quality assessment | Pass |
| Low-light rejection | Pass |
| Voice-triggered nameplate capture | Pass |
| Voice-triggered damage capture | Pass |
| Unsupported command handling | Pass |
| Missing command parameters | Pass |
| Capture without active session | Pass |
| Backend connectivity | Pass |
| Nameplate extraction | Pass |
| Damage extraction | Pass |
| Backend note extraction | Pass |
| Mobile structured voice notes | Incomplete |
| Inspection capture saving | Pass |
| Persistence across restarts | Not verified |
| Offline queue recovery | Fail |
| JSON export validation | Not verified |
| Estimate mapping validation | Not verified |
| Complete session lifecycle | Incomplete |

Functional success does not establish extraction accuracy.

## 4. Image Quality Assessment

The analyzer uses brightness, Laplacian variance, edge density and central-region edge density.

| Metric | Threshold |
|---|---|
| Minimum brightness | 45 |
| Maximum brightness | 235 |
| Minimum blur score | 100 |
| Minimum edge density | 0.025 |
| Minimum central edge density | 0.015 |

### Recorded Measurements

| Capture | Brightness | Blur score | Edge density | Central edge density | Latency | Result |
|---|---:|---:|---:|---:|---:|---|
| 1 | 115.39 | 1672.35 | 0.1623 | 0.3181 | 46 ms | Accepted |
| 2 | 113.22 | 1810.64 | 0.1657 | 0.3349 | 40 ms | Accepted |
| 3 | 121.32 | 1166.13 | 0.1698 | 0.3678 | 41 ms | Accepted |
| 4 | 129.68 | 238.27 | 0.0991 | 0.2202 | 38 ms | Accepted |
| 5 | 135.72 | 101.78 | 0.0416 | 0.0810 | 39 ms | Accepted |
| 6 | 118.06 | 228.35 | 0.1364 | 0.2150 | 42 ms | Accepted |
| 7 | 17.64 | 809.60 | 0.0538 | 0.0000 | 52 ms | Rejected |

- Total measured captures: 7
- Accepted: 6
- Rejected: 1
- Acceptance rate: 85.71%
- Mean latency: 42.57 ms
- Minimum latency: 38 ms
- Maximum latency: 52 ms

The rejected image was flagged for low light and possible poor framing.

Acceptance rate is not classification accuracy because independent ground-truth labels were unavailable.

## 5. Multimodal Extraction

### Nameplate Extraction

| Field | Extracted value | Model confidence |
|---|---|---:|
| Manufacturer | ASUS | 100% |
| Model number | Unknown | 0% |
| Serial number | Unknown | 0% |
| Manufacture date | Unknown | 0% |

Backend latency: 3711.01 ms.

The input contained laptop branding rather than a complete nameplate. Branding alone does not conclusively establish the manufacturer.

### Damage Extraction

| Field | Extracted value | Model confidence |
|---|---|---:|
| Room | Kitchen | 100% |
| Surface | Wall | 100% |
| Damage type | Staining | 70% |
| Approximate size | Unknown | 0% |

Backend latency: 5882.64 ms.

The model described faint horizontal marks and minor discoloration. Physical dimensions were not estimated because no reliable scale reference was available.

Room and surface were supplied by the inspection command.

### Structured Note Extraction

Input: Water leakage near the kitchen window.

The backend extracted kitchen as the room, window as the surface and water leakage as the observation. Recommended action remained unknown.

Backend latency: 2369.11 ms.

Mobile voice-note integration remains incompletely tested.

## 6. Latency Summary

| Operation | Latency |
|---|---:|
| Mean local quality assessment | 42.57 ms |
| Nameplate extraction | 3711.01 ms |
| Damage extraction | 5882.64 ms |
| Note extraction | 2369.11 ms |
| Mean Android-triggered image extraction | 4796.83 ms |

These are preliminary component measurements, not complete end-to-end latency benchmarks.

## 7. Voice Command Evaluation

Seven preliminary command scenarios were attempted. Six completed successfully.

Observed functional success rate: 85.71%.

Premature speech recognition termination was observed. Continuous hands-free recognition requires further validation.

## 8. Five Observed Failure Cases

These are observed limitations, not ranked extraction errors from a completed benchmark.

### Low-light capture

Insufficient brightness resulted in image rejection.

Mitigation: improve lighting and retake.

### Incomplete nameplate

Model number, serial number and manufacture date were unavailable.

Mitigation: capture the complete equipment identification plate.

### Missing physical scale

Damage dimensions could not be reliably estimated.

Mitigation: include a measuring tape or known-size reference.

### Premature speech recognition

Some commands were truncated.

Mitigation: improve recognition lifecycle and retry handling.

### Offline queue

The pending upload count did not increase during offline testing.

Mitigation: verify durable persistence before network processing and correct queue state transitions.

## 9. Network Recovery

Backend connectivity failed after the development computer's IP address changed.

Connectivity was restored by updating the Android backend URL and connecting both devices to a compatible Wi-Fi network.

This demonstrates manual connectivity recovery, not automatic offline upload recovery.

## 10. Dataset Limitations

The required evaluation dataset was not completed before submission.

Outstanding requirements:

- At least 40 real inspection frames.
- At least 10 nameplate images.
- At least 10 low-light images.
- Independent ground-truth annotations.
- Field-level extraction accuracy.
- Image quality precision and recall.
- Confidence calibration.
- Comprehensive offline recovery testing.

Model-generated confidence scores are not independently measured accuracy.

## 11. Proposed Evaluation Methodology

Field-level accuracy should be calculated as correctly extracted fields divided by total evaluated fields.

Separate metrics should be reported for manufacturer, model number, serial number, manufacture date, damage type and approximate size.

Unknown predictions should be evaluated against field visibility.

Quality assessment should be evaluated using a confusion matrix, precision, recall and false rejection rates.

## 12. Conclusion

FieldCapture demonstrates wearable simulation, native Android camera capture, local image quality assessment, voice-triggered inspection, multimodal extraction and inspection record saving.

Offline recovery, comprehensive accuracy evaluation, export validation and production reliability remain incomplete.

The current implementation is a functional prototype rather than a production-ready inspection system.
