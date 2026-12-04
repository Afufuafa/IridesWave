# IridesWave Trust & Licensing Commitment

This document states the long-term open-source, branding, and ethical-AI commitments of **IridesWave** (`com.irideswave.daw`), maintained by **Afufuafa**.

---

## 1. Irrevocable GNU GPL v3.0 Commitment

IridesWave is free and open-source software licensed under the **GNU General Public License v3.0 (`GPL-3.0-only`)**. See [LICENSE](LICENSE) for the full license text.

- **Permanent Availability**: Every version of IridesWave published under GNU GPL v3.0 remains permanently available under GNU GPL v3.0. Rights granted under GPL-3.0 for published releases cannot and will not be retroactively revoked.
- **No Bait-and-Switch**: Core DAW functionality — including the C++17 real-time audio engine, built-in synthesizers and SoundFont engine, CLAP/AAP plugin hosting, OpenUtau/DiffSinger vocal synthesis integration, `IridesStudioLink` desktop companion, and the BYOK Irides Assistant — is developed in the open on the main GPL-3.0 track.

## 2. Dual-Licensing & Distribution Transparency

To support sustainable independent development, the author reserves the right to offer optional commercial licenses or paid convenience builds (such as signed app-store distributions or enterprise/OEM dual licensing) in the future.

If any commercial licensing or paid store builds are ever offered:
- The **GPL-3.0 main development track will continue** with full source code transparency;
- Anyone may continue to build, modify, and redistribute IridesWave from source under the terms of GNU GPL v3.0;
- Any future contributor license agreements (CLAs) or dual-licensing changes will be clearly documented and never applied silently.

## 3. Brand, Package ID & Artwork Reservation

While IridesWave's **source code** is licensed under GNU GPL v3.0, **trademark, brand identity, and original artwork rights remain reserved by the author (`Afufuafa`)**:

- The project name **"IridesWave"** (and its Chinese name **"光波"** in the context of this DAW);
- The official Android application ID **`com.irideswave.daw`**;
- The original spiral-wave visual logo and launcher iconography (including `app/src/main/res/drawable/ic_irides_logo.png`, `app/src/main/res/mipmap-*/ic_launcher*`, `desktop-bridge/IridesStudioLink.ico`, and `desktop-bridge/studio-link/web/logo.png`).

**For Forks & Modified Redistributions**:
You are welcome to fork, study, modify, and redistribute IridesWave under GNU GPL v3.0. However, if you distribute a modified build or derivative application, you **must**:
1. Rename the application so it does not claim to be official **IridesWave**;
2. Change the Android `applicationId` away from `com.irideswave.daw`;
3. Replace the official spiral-wave logo and launcher icons with your own distinct artwork;
4. Clearly note your modifications and retain all required GPL-3.0 and third-party license notices (`LICENSE` and `THIRD_PARTY_LICENSES.md`).

This protects musicians from counterfeit APKs and impersonated builds while preserving every freedom granted by GPL-3.0.

## 4. Human-First AI Philosophy

**Irides Assistant** is built around a strict **human-first creative principle**:

- **Co-Pilot, Not Replacement**: AI is positioned as a technical assistant, mix/project diagnostician, theory/harmony sounding board, and repetitive-editing helper. Aesthetic direction, musical intent, and final artistic ownership always belong to the human musician.
- **Bring Your Own Key (BYOK)**: You configure your own LLM provider, endpoint, and API key (including local/self-hosted OpenAI-compatible models). IridesWave enforces **zero forced cloud lock-in** and **zero subscription wall**.
- **Zero Telemetry & Zero Hidden Training**: IridesWave does not collect analytics, does not silently upload your projects, MIDI, lyrics, or audio recordings to author-owned servers, and never uses your music to train models. Network calls occur only when you explicitly invoke the AI assistant, download an open-source vocal resource, or connect to your own `IridesStudioLink` PC companion.

## 5. Upstream Ecosystem Respect

IridesWave builds upon and interoperates with open audio standards and community ecosystems (Oboe, AAP, CLAP, TinySoundFont, GeneralUser GS, ONNX Runtime, OpenUtau, DiffSinger). Non-commercial community weights (such as OpenVPI `CC BY-NC-SA 4.0` vocoders) are strictly excluded from this repository and release APKs, and are only optionally fetched directly by end users under their upstream terms. Full attributions live in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md).
