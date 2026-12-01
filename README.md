# FieldCapture



AI-powered field inspection application built using Meta Wearables Device Access Toolkit (DAT) SDK 1.0.0, native Android and Google Gemini.



## Overview

Demo Video:
https://drive.google.com/file/d/1BK20udtXd9mwKiZXxtWl_14XEtGaKKCn/view?usp=drivesdk



FieldCapture is a prototype designed to simplify property inspections through wearable camera integration, voice-controlled image capture, automated visual quality assessment and structured AI-powered information extraction.



The application uses the Meta Mock Device Kit to simulate Ray-Ban Meta glasses using an Android phone, without requiring physical smart glasses.



## Features



- Mock glasses pairing and connection management.

- Live camera streaming and native photo capture.

- Voice-triggered inspection commands.

- On-device image quality assessment and retake recommendations.

- AI-powered equipment nameplate extraction.

- Damage classification and structured descriptions.

- Field-level confidence scores and supporting evidence.

- SQLite-based inspection job storage.

- Estimate line-item mapping and JSON export implementation.

- Offline upload queue implementation, with recovery limitations.



## Technology Stack



| Component | Technology |

|---|---|

| Mobile application | Kotlin, Jetpack Compose |

| Wearable integration | Meta Wearables DAT SDK 1.0.0 |

| Device simulation | Meta Mock Device Kit |

| Voice recognition | Android SpeechRecognizer |

| Image quality assessment | Native Kotlin |

| Backend | Python, FastAPI |

| Multimodal AI | Gemini 2.5 Flash |

| Local storage | SQLite |

| Communication | REST API, JSON, multipart HTTP |



## System Architecture



```mermaid

flowchart TD

&#x20;   A\[Meta Mock Glasses] --> B\[DAT SDK Camera Session]

&#x20;   B --> C\[Android Application]

&#x20;   D\[Phone Microphone] --> E\[Voice Command Parser]

&#x20;   E --> C

&#x20;   C --> F\[Image Quality Analyzer]

&#x20;   F -->|Rejected| G\[Retake Recommendation]

&#x20;   G --> C

&#x20;   F -->|Accepted| H\[Inspection Processing]

&#x20;   H --> I\[FastAPI Backend]

&#x20;   I --> J\[Gemini Vision]

&#x20;   J --> I

&#x20;   I --> K\[Structured Extraction]

&#x20;   K --> L\[SQLite Inspection Repository]

&#x20;   H --> M\[Offline Queue]

&#x20;   M --> I

&#x20;   L --> N\[Estimate Mapper]

&#x20;   N --> O\[JSON Export]

```



The diagram represents the implemented component architecture. Offline recovery and export have not completed end-to-end validation.



## Repository Structure

```text
fieldcapture/
├── android/
├── backend/
├── docs/
├── examples/
└── README.md
```



## Setup Instructions



### Prerequisites



- Android Studio with the required Android SDK.

- Physical Android device with USB debugging enabled.

- Python 3.12.

- Gemini API key.

- Git.

- Phone and development computer connected to the same local network.



### 1. Backend Setup



```bash

cd backend

python -m venv .venv

```



Activate the virtual environment on Windows:



```powershell

.\\.venv\\Scripts\\Activate.ps1

```



Install dependencies:



```bash

pip install -r requirements.txt

```



Create a `.env` file inside the backend directory:



```env

GEMINI\_API\_KEY=your\_api\_key

GEMINI\_MODEL=gemini-2.5-flash

```



Start the server:



```bash

python -m uvicorn app.main:app --host 0.0.0.0 --port 8765

```



Verify the backend:



```text

http://127.0.0.1:8765/health

```



Interactive API documentation is available at:



```text

http://127.0.0.1:8765/docs

```



### 2. Android Setup



Open the `android` directory in Android Studio.



Locate:



```text

app/src/main/java/com/example/fieldcapture/network/FieldCaptureApiClient.kt

```



Update the backend base URL with your development computer's local IPv4 address and port 8765.



Build and install the debug APK:



```powershell

.\\gradlew.bat assembleDebug

adb install -r .\\app\\build\\outputs\\apk\\debug\\app-debug.apk

```



Launch FieldCapture and verify backend connectivity.



Setup assumes that Android SDK dependencies and the required development tools are already installed.



## Inspection Workflow



1\. Create or select an inspection job.

2\. Connect the simulated Ray-Ban Meta glasses.

3\. Start the camera session.

4\. Activate voice recognition.

5\. Issue an inspection command.

6\. Review image quality and retake if necessary.

7\. Process the accepted capture using the AI backend.

8\. Review extracted fields, confidence scores and evidence.

9\. Save the inspection record.



## Supported Voice Commands



| Command | Purpose |

|---|---|

| Capture nameplate | Extract equipment identification fields |

| Capture damage kitchen wall | Capture damage with room and surface context |

| Capture damage living room ceiling | Inspect ceiling damage |

| Note water leakage near the window | Request structured inspection note extraction |



Android's native speech recognition uses the phone microphone as a fallback because physical wearable hardware was unavailable during development.



## AI Extraction



The backend supports three extraction endpoints:



- `POST /api/extract/nameplate`

- `POST /api/extract/damage`

- `POST /api/extract/note`



Nameplate extraction includes manufacturer, model number, serial number and manufacture date.



Damage extraction includes room, surface, damage type, approximate size and description.



The extraction pipeline returns structured fields with confidence scores and supporting evidence. Missing or unreadable information is represented as unknown rather than intentionally guessed.



Physical damage dimensions are not estimated without a reliable scale reference.



## Image Quality Assessment



Image quality is evaluated locally before AI processing using:



- Average image brightness.

- Laplacian variance for blur detection.

- Edge density.

- Central-region edge density for approximate framing assessment.



This reduces unnecessary backend requests and provides immediate retake recommendations.



## Preliminary Testing



Testing was performed using a physical Android phone and the Meta Mock Device Kit.



| Test | Observed result |

|---|---|

| Mock device pairing | Successful |

| Camera streaming | Successful |

| Native photo capture | Successful |

| Local quality assessment | Successful |

| Voice-triggered nameplate capture | Successful |

| Voice-triggered damage capture | Successful |

| Android-to-backend communication | Successful |

| Inspection capture saving | Successful |

| Offline queue recovery | Pending count did not increase during offline testing |



Seven preliminary image quality measurements produced an average processing latency of approximately 42.6 ms.



Two Android-triggered AI extraction requests produced backend processing latencies of approximately 3.71 seconds and 5.88 seconds.



These are preliminary functional measurements, not statistically validated accuracy benchmarks.



## Security Considerations



- Gemini API credentials are stored in the backend environment file.

- The `.env` file is excluded from version control.

- API credentials are not embedded in the Android application.

- Local HTTP communication is intended for trusted development networks.

- Production deployment would require authentication, HTTPS and stronger access controls.



## Known Limitations



- Physical Ray-Ban Meta glasses were not available for hardware validation.

- Offline upload recovery did not pass the final functional test.

- The backend address is currently configured in the Android client.

- Speech recognition can terminate prematurely during spoken commands.

- Structured voice-note integration requires additional testing.

- Complete registration, permission and session recovery scenarios require further validation.

- JSON export and estimate mapping are implemented but require end-to-end validation.

- Image quality thresholds are heuristic and require calibration.

- AI confidence scores are model-reported and are not statistically calibrated.

- The required 40-frame evaluation and field-level accuracy benchmark remain incomplete.



## Two-Week Improvement Roadmap



### Week 1



- Resolve offline queue persistence and retry handling.

- Add configurable backend connectivity.

- Improve voice recognition reliability.

- Validate session pause, resume and disconnect recovery.

- Complete real inspection walkthroughs.



### Week 2



- Collect and annotate a representative evaluation dataset.

- Measure field-level extraction accuracy.

- Calibrate image quality thresholds.

- Validate estimate mapping and JSON exports.

- Introduce authenticated HTTPS communication.

- Test with physical wearable hardware when available.



## Project Status



FieldCapture is a functional proof of concept demonstrating wearable-assisted inspection, local image quality assessment, multimodal AI extraction and structured inspection storage. Additional validation and reliability improvements are required before production deployment.


