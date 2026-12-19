# On-device image generation

Tapping a style runs Stable Diffusion 1.5 (LCM, 8-bit) image-to-image on the phone. This replaces the MNN and Sana candidates described in the older engine documents.

- **Engine:** stable-diffusion.cpp (MIT), pinned by commit in `app/src/main/cpp/CMakeLists.txt`, CPU only.
- **Model:** downloaded once after consent (1.8 GB, unmetered Wi-Fi), resumed if interrupted, checked by size and SHA-256. Pinned in `LocalDiffusionEngine.kt`.
- **Licences:** model CreativeML OpenRAIL-M (LCM-LoRA: OpenRAIL++-M), decoder MIT. The model's use restrictions apply to users.
- **Phone needs:** 64-bit ARMv8.2 with dot product and FP16, and about 1.5 GB of free memory.
- **Output:** about 384x512, matching the photo's shape.

## Status
`engine-smoke.yml` runs the same generation code with the real model on a GitHub machine. Speed, memory and heat on real phones are not measured yet.

## Known limits
- Faces and small details can change, more so at higher intensity.
- Camera-angle styles cannot truly move the camera.
- Generation stops if Android closes the app in the background.
- HD Enhance and automatic photo recognition still have no model.
