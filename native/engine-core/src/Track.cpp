#include "irideswave/engine/Track.h"
#include <algorithm>
#include <cctype>
#include <cmath>
#include <cstring>

namespace irideswave {

namespace {
bool containsCaseInsensitive(const std::string& haystack, const char* needle) {
    if (!needle || !*needle) return false;
    const size_t nLen = std::strlen(needle);
    if (haystack.size() < nLen) return false;
    for (size_t i = 0; i + nLen <= haystack.size(); ++i) {
        bool match = true;
        for (size_t j = 0; j < nLen; ++j) {
            const auto a = static_cast<unsigned char>(haystack[i + j]);
            const auto b = static_cast<unsigned char>(needle[j]);
            if (std::tolower(a) != std::tolower(b)) {
                match = false;
                break;
            }
        }
        if (match) return true;
    }
    return false;
}
} // namespace

Track::Track(int32_t index) : index_(index) {
    for (auto& s : sendLevels_) {
        s.store(0.0f, std::memory_order_relaxed);
    }
}

void Track::prepare(double sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = (sampleRate > 8000.0) ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp(maxBlockFrames, 32, kMaxBlockFrames);
    for (auto& slot : devices_) {
        auto dev = std::atomic_load_explicit(&slot, std::memory_order_acquire);
        if (dev) {
            dev->prepare(sampleRate_, maxBlockFrames_);
        }
    }
}

void Track::reset() noexcept {
    for (size_t k = 0; k < devAutoActive_.size(); ++k) {
        restoreDeviceAutoOverride(k);
    }
    for (auto& slot : devices_) {
        auto dev = std::atomic_load_explicit(&slot, std::memory_order_acquire);
        if (dev) {
            dev->reset();
        }
    }
    lastAutoPitchBend_ = 0.0f;
    autoSvfIc1L_ = autoSvfIc2L_ = 0.0f;
    autoSvfIc1R_ = autoSvfIc2R_ = 0.0f;
    for (auto& ws : wsolaSlots_) {
        ws.reset();
    }
    wsolaUsageCounter_ = 0;
    cachedTargetGainL_ = 0.0f;
    cachedTargetGainR_ = 0.0f;
    cachedSendA_ = 0.0f;
    cachedSendB_ = 0.0f;
    wasAudible_ = true;
    needsMuteFlush_ = false;
    lastBlockSkipped_ = false;
    meterPeakL_.store(0.0f, std::memory_order_relaxed);
    meterPeakR_.store(0.0f, std::memory_order_relaxed);
    meterRmsL_.store(0.0f, std::memory_order_relaxed);
    meterRmsR_.store(0.0f, std::memory_order_relaxed);
}

void Track::restoreDeviceAutoOverride(size_t autoIdx) noexcept {
    if (autoIdx >= devAutoActive_.size() || !devAutoActive_[autoIdx]) return;
    const int32_t s = devAutoSlot_[autoIdx];
    const int32_t pId = devAutoParamId_[autoIdx];
    if (s >= 0 && s < kMaxDevicesPerTrack && pId >= 0) {
        auto dev = std::atomic_load_explicit(&devices_[static_cast<size_t>(s)], std::memory_order_acquire);
        if (dev) {
            dev->setParameter(pId, devAutoSavedBase_[autoIdx]);
        }
    }
    devAutoActive_[autoIdx] = false;
    devAutoSlot_[autoIdx] = -1;
    devAutoParamId_[autoIdx] = -1;
}

void Track::setDeviceParameter(int32_t slotIndex, int32_t paramId, float value) noexcept {
    if (slotIndex < 0 || slotIndex >= kMaxDevicesPerTrack) return;
    auto dev = std::atomic_load_explicit(&devices_[static_cast<size_t>(slotIndex)], std::memory_order_acquire);
    if (dev) {
        dev->setParameter(paramId, value);
    }
    for (size_t k = 0; k < devAutoActive_.size(); ++k) {
        if (devAutoActive_[k] && devAutoSlot_[k] == slotIndex && devAutoParamId_[k] == paramId) {
            devAutoSavedBase_[k] = value;
        }
    }
}

void Track::refreshAutoTargets() {
    auto targets = std::make_shared<DeviceAutoTargets>();
    int cutoffPrio = 0;
    int resoPrio = 0;
    int morphPrio = 0;

    auto setIfHigher = [](DeviceAutoTarget& dst, int& curPrio, int prio,
                          int32_t slot, int32_t paramId, float mn, float mx) {
        if (prio > curPrio) {
            curPrio = prio;
            dst.slot = slot;
            dst.paramId = paramId;
            dst.minVal = mn;
            dst.maxVal = (mx > mn) ? mx : (mn + 1.0f);
        }
    };

    for (int32_t s = 0; s < kMaxDevicesPerTrack; ++s) {
        auto dev = std::atomic_load_explicit(&devices_[static_cast<size_t>(s)], std::memory_order_acquire);
        if (!dev) continue;
        const char* pidRaw = dev->getPluginId();
        const std::string pid = pidRaw ? std::string(pidRaw) : std::string();

        if (pid == "urn:irideswave:fx:studio-filter") {
            setIfHigher(targets->cutoff, cutoffPrio, 100, s, 1, 0.0f, 1.0f);
            setIfHigher(targets->reso, resoPrio, 100, s, 2, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:wavetable") {
            setIfHigher(targets->cutoff, cutoffPrio, 90, s, 11, 0.0f, 1.0f);
            setIfHigher(targets->reso, resoPrio, 90, s, 12, 0.0f, 1.0f);
            setIfHigher(targets->morph, morphPrio, 100, s, 1, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:fm-synth") {
            setIfHigher(targets->cutoff, cutoffPrio, 80, s, 4, 0.0f, 1.0f);
            setIfHigher(targets->morph, morphPrio, 80, s, 2, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:sub-808") {
            setIfHigher(targets->cutoff, cutoffPrio, 80, s, 4, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:grand-piano") {
            setIfHigher(targets->cutoff, cutoffPrio, 70, s, 1, 0.0f, 1.0f);
            setIfHigher(targets->reso, resoPrio, 70, s, 3, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:orchestra") {
            setIfHigher(targets->cutoff, cutoffPrio, 70, s, 3, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:choir-pad") {
            setIfHigher(targets->morph, morphPrio, 80, s, 1, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:guitar-pluck") {
            setIfHigher(targets->cutoff, cutoffPrio, 70, s, 1, 0.0f, 1.0f);
            setIfHigher(targets->morph, morphPrio, 65, s, 2, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:electric-piano") {
            setIfHigher(targets->morph, morphPrio, 65, s, 1, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:ethnic-wind") {
            setIfHigher(targets->cutoff, cutoffPrio, 70, s, 1, 0.0f, 1.0f);
            setIfHigher(targets->reso, resoPrio, 70, s, 4, 0.0f, 1.0f);
            setIfHigher(targets->morph, morphPrio, 65, s, 2, 0.0f, 1.0f);
        } else if (pid == "urn:irideswave:instrument:soundfont-sampler") {
            setIfHigher(targets->cutoff, cutoffPrio, 70, s, 2, 0.0f, 1.0f);
        } else {
            // Generic plugin parameter discovery (CLAP / AAP / Remote VST3)
            const int32_t pCount = std::min(dev->getParameterCount(), 64);
            for (int32_t i = 0; i < pCount; ++i) {
                const auto desc = dev->getParameterDescriptor(i);
                if (desc.maxValue <= desc.minValue) continue;
                if (containsCaseInsensitive(desc.name, "cutoff") ||
                    containsCaseInsensitive(desc.name, "filter freq") ||
                    containsCaseInsensitive(desc.name, "lowpass") ||
                    containsCaseInsensitive(desc.name, "brightness")) {
                    setIfHigher(targets->cutoff, cutoffPrio, 50, s, desc.id, desc.minValue, desc.maxValue);
                } else if (containsCaseInsensitive(desc.name, "reso")) {
                    setIfHigher(targets->reso, resoPrio, 50, s, desc.id, desc.minValue, desc.maxValue);
                } else if (containsCaseInsensitive(desc.name, "morph") ||
                           containsCaseInsensitive(desc.name, "wavetable") ||
                           containsCaseInsensitive(desc.name, "wave pos") ||
                           containsCaseInsensitive(desc.name, "frame")) {
                    setIfHigher(targets->morph, morphPrio, 50, s, desc.id, desc.minValue, desc.maxValue);
                }
            }
        }
    }

    retireSwap(autoTargets_, std::shared_ptr<const DeviceAutoTargets>(std::move(targets)));
}

bool Track::setDevice(int32_t slotIndex, std::shared_ptr<AudioNode> node) {
    if (slotIndex < 0 || slotIndex >= kMaxDevicesPerTrack) return false;
    if (node) {
        node->prepare(sampleRate_, maxBlockFrames_);
    }
    retireSwap(devices_[static_cast<size_t>(slotIndex)], std::move(node));
    refreshAutoTargets();
    return true;
}

void Track::removeDevice(int32_t slotIndex) {
    if (slotIndex < 0 || slotIndex >= kMaxDevicesPerTrack) return;
    retireSwap(devices_[static_cast<size_t>(slotIndex)], std::shared_ptr<AudioNode>{});
    refreshAutoTargets();
}

std::shared_ptr<AudioNode> Track::getDevice(int32_t slotIndex) const {
    if (slotIndex < 0 || slotIndex >= kMaxDevicesPerTrack) return nullptr;
    return std::atomic_load_explicit(&devices_[static_cast<size_t>(slotIndex)], std::memory_order_acquire);
}

int32_t Track::getActiveDeviceCount() const noexcept {
    int32_t count = 0;
    for (const auto& slot : devices_) {
        if (std::atomic_load_explicit(&slot, std::memory_order_acquire)) ++count;
    }
    return count;
}

void Track::processDspOnly(const TransportSnapshot& transport,
                           const TransportClock& clock,
                           int32_t numFrames,
                           bool anyTrackSoloed,
                           bool transportDiscontinuity,
                           const MidiEventBuffer* liveMidiIn) noexcept {
    if (numFrames <= 0) {
        lastBlockSkipped_ = true;
        return;
    }

    const bool audible = anyTrackSoloed ? solo_.load(std::memory_order_relaxed)
                                        : !muted_.load(std::memory_order_relaxed);

    scratchMidi_.clear();

    if (!audible) {
        if (wasAudible_) {
            arrangement_.flushAllActiveNotes(0, scratchMidi_);
            scratchMidi_.push(MidiEvent::cc(0, 0, 123, 0.0f));
            wasAudible_ = false;
            needsMuteFlush_ = true;
        }
        if (!needsMuteFlush_ && smoothedGainL_ < 1e-4f && smoothedGainR_ < 1e-4f && scratchMidi_.count == 0) {
            smoothedGainL_ = 0.0f;
            smoothedGainR_ = 0.0f;
            cachedTargetGainL_ = 0.0f;
            cachedTargetGainR_ = 0.0f;
            cachedSendA_ = 0.0f;
            cachedSendB_ = 0.0f;
            lastBlockSkipped_ = true;
            meterPeakL_.store(0.0f, std::memory_order_relaxed);
            meterPeakR_.store(0.0f, std::memory_order_relaxed);
            meterRmsL_.store(0.0f, std::memory_order_relaxed);
            meterRmsR_.store(0.0f, std::memory_order_relaxed);
            return;
        }
        needsMuteFlush_ = false;
    } else {
        wasAudible_ = true;
        needsMuteFlush_ = false;
    }

    lastBlockSkipped_ = false;
    StereoBufferView audio = scratchAudio_.view(numFrames);
    audio.clear();

    // 1. Collect Arrangement Timeline & Session Clip events for this block (only when audible)
    if (audible) {
        if (transport.playing) {
            arrangement_.processRange(transport.beatPosition, transport.blockEndBeat,
                                      clock, 0, numFrames, transportDiscontinuity, scratchMidi_);
        } else if (transportDiscontinuity) {
            arrangement_.flushAllActiveNotes(0, scratchMidi_);
        }
        launcher_.processBlock(transport, clock, numFrames, scratchMidi_);

        // 2. Merge live keyboard / external MIDI input if routed to this track
        if (liveMidiIn && liveMidiIn->count > 0) {
            for (int32_t i = 0; i < liveMidiIn->count; ++i) {
                scratchMidi_.push(liveMidiIn->events[i]);
            }
        }
    }

    // 2b. Evaluate Pitch Bend Automation Envelope (if any) and inject PitchBend MIDI event
    // Control points only affect the curve from the first point onward; prior beats stay at 0.
    if (transport.playing) {
        auto pitchPts = std::atomic_load_explicit(&pitchAutomation_, std::memory_order_acquire);
        if (pitchPts && !pitchPts->empty()) {
            const double b = transport.beatPosition;
            float bend = 0.0f;
            if (b < pitchPts->front().songBeat - 1e-9) {
                bend = 0.0f;
            } else if (b >= pitchPts->back().songBeat - 1e-9) {
                bend = pitchPts->back().isEndBoundary ? 0.0f : pitchPts->back().bipolarBend;
            } else {
                size_t lo = 0;
                size_t hi = pitchPts->size() - 1;
                while (lo + 1 < hi) {
                    const size_t mid = lo + ((hi - lo) >> 1);
                    if ((*pitchPts)[mid].songBeat <= b) lo = mid;
                    else hi = mid;
                }
                const auto& p0 = (*pitchPts)[lo];
                const auto& p1 = (*pitchPts)[hi];
                if (p0.isEndBoundary && !p1.isEndBoundary) {
                    bend = 0.0f;
                } else {
                    const double span = p1.songBeat - p0.songBeat;
                    if (span <= 1e-6) {
                        bend = p1.bipolarBend;
                    } else {
                        const float t = static_cast<float>(std::clamp((b - p0.songBeat) / span, 0.0, 1.0));
                        bend = p0.bipolarBend + (p1.bipolarBend - p0.bipolarBend) * t;
                    }
                }
            }
            if (std::fabs(bend - lastAutoPitchBend_) > 1e-4f || transportDiscontinuity) {
                scratchMidi_.push(MidiEvent::pitchBend(0, 0, std::clamp(bend, -1.0f, 1.0f)));
                lastAutoPitchBend_ = bend;
            }
        } else if (std::fabs(lastAutoPitchBend_) > 1e-4f) {
            scratchMidi_.push(MidiEvent::pitchBend(0, 0, 0.0f));
            lastAutoPitchBend_ = 0.0f;
        }
    } else if (std::fabs(lastAutoPitchBend_) > 1e-4f) {
        scratchMidi_.push(MidiEvent::pitchBend(0, 0, 0.0f));
        lastAutoPitchBend_ = 0.0f;
    }

    // 2c. Evaluate Ordinary Parameter Automation Envelopes (Filter Cutoff, Resonance, Morph)
    auto trackAuto = std::atomic_load_explicit(&trackAutomation_, std::memory_order_acquire);
    auto autoTargets = std::atomic_load_explicit(&autoTargets_, std::memory_order_acquire);
    bool useTrackFallbackFilter = false;
    float fallbackCutoffNorm = 1.0f;
    float fallbackResoNorm = 0.12f;

    auto applyDeviceAutoLane = [&](size_t autoIdx, size_t laneIdx, const DeviceAutoTarget* target,
                                   bool& claimedByDevice, float& outNormVal, bool& hasLaneVal) noexcept {
        float v = 0.5f;
        hasLaneVal = (transport.playing && trackAuto && trackAuto->sampleLane(laneIdx, transport.beatPosition, v));
        outNormVal = v;
        claimedByDevice = false;
        if (hasLaneVal && target && target->slot >= 0 && target->slot < kMaxDevicesPerTrack && target->paramId >= 0) {
            auto dev = std::atomic_load_explicit(&devices_[static_cast<size_t>(target->slot)], std::memory_order_acquire);
            if (dev && !dev->isBypassed()) {
                if (!devAutoActive_[autoIdx] || devAutoSlot_[autoIdx] != target->slot || devAutoParamId_[autoIdx] != target->paramId) {
                    restoreDeviceAutoOverride(autoIdx);
                    devAutoSavedBase_[autoIdx] = dev->getParameter(target->paramId);
                    devAutoSlot_[autoIdx] = target->slot;
                    devAutoParamId_[autoIdx] = target->paramId;
                    devAutoActive_[autoIdx] = true;
                }
                const float mapped = target->minVal + std::clamp(v, 0.0f, 1.0f) * (target->maxVal - target->minVal);
                dev->setParameter(target->paramId, mapped);
                claimedByDevice = true;
                return;
            }
        }
        restoreDeviceAutoOverride(autoIdx);
    };

    {
        bool cutClaimed = false, cutHas = false;
        float cutVal = 1.0f;
        applyDeviceAutoLane(0, TrackAutomationSet::kFilterCutoff,
                            autoTargets ? &autoTargets->cutoff : nullptr,
                            cutClaimed, cutVal, cutHas);

        bool resClaimed = false, resHas = false;
        float resVal = 0.12f;
        applyDeviceAutoLane(1, TrackAutomationSet::kFilterReso,
                            autoTargets ? &autoTargets->reso : nullptr,
                            resClaimed, resVal, resHas);

        bool morphClaimed = false, morphHas = false;
        float morphVal = 0.5f;
        applyDeviceAutoLane(2, TrackAutomationSet::kWavetableMorph,
                            autoTargets ? &autoTargets->morph : nullptr,
                            morphClaimed, morphVal, morphHas);

        if ((cutHas && !cutClaimed) || (resHas && !resClaimed)) {
            useTrackFallbackFilter = true;
            if (cutHas && !cutClaimed) fallbackCutoffNorm = std::clamp(cutVal, 0.0f, 1.0f);
            if (resHas && !resClaimed) fallbackResoNorm = std::clamp(resVal, 0.0f, 1.0f);
        }
    }

    if (scratchMidi_.count > 1) {
        scratchMidi_.sortBySampleOffset();
    }

    // 3. Process Device Chain (Instrument -> Audio Effects) using atomic shared_ptr snapshots!
    ProcessContext ctx;
    ctx.sampleRate = transport.sampleRate;
    ctx.bpm = transport.bpm;
    ctx.numFrames = numFrames;
    ctx.transportPlaying = transport.playing;
    ctx.beatPosition = transport.beatPosition;
    ctx.midiIn = &scratchMidi_;
    ctx.midiOut = nullptr;

    // 3a. Process Slot 0 Instrument (if any)
    auto slot0 = std::atomic_load_explicit(&devices_[0], std::memory_order_acquire);
    if (slot0 && !slot0->isBypassed() && slot0->getKind() == NodeKind::Instrument) {
        slot0->process(audio, ctx);
        audio.sanitize();
    }

    // 3b. Mix sample-accurate Arrangement Audio Clips BEFORE Audio Effects (lock-free atomic shared_ptr read)
    if (transport.playing) {
        auto clips = std::atomic_load_explicit(&audioClips_, std::memory_order_acquire);
        if (clips && !clips->empty()) {
            const double secPerBeat = 60.0 / std::max(20.0, transport.bpm);
            const double beatsPerFrame = (transport.sampleRate > 0.0)
                ? (transport.bpm / (60.0 * transport.sampleRate))
                : 0.0;
            const double microFadeBeats = std::min(0.02, 0.002 / std::max(0.05, secPerBeat));
            auto evalFadeGain = [](double t01, float curve, bool equalPowerCrossfade) noexcept -> float {
                const float t = static_cast<float>(std::clamp(t01, 0.0, 1.0));
                if (equalPowerCrossfade) {
                    return std::sin(t * 1.57079632679f);
                }
                const float c = std::clamp(curve, -1.0f, 1.0f);
                if (std::fabs(c) < 1e-3f) return t;
                if (c > 0.0f) {
                    const float ep = std::sin(t * 1.57079632679f);
                    return t + (ep - t) * c;
                }
                const float concave = t * t * (2.0f - t * 0.0f);
                return t + (concave - t) * (-c);
            };
            for (size_t clipIdx = 0; clipIdx < clips->size(); ++clipIdx) {
                const auto& ac = (*clips)[clipIdx];
                if (!ac.left || !ac.right || ac.left->empty() || ac.lengthBeats <= 0.0) continue;
                const double clipEndBeat = ac.startBeat + ac.lengthBeats;
                if (transport.blockEndBeat <= ac.startBeat || transport.beatPosition >= clipEndBeat) {
                    continue;
                }
                // Compute effective Fade In / Fade Out + automatic Equal-Power Crossfade on overlapping same-track clips
                double effFadeIn = std::clamp(ac.fadeInBeats, 0.0, ac.lengthBeats * 0.95);
                double effFadeOut = std::clamp(ac.fadeOutBeats, 0.0, ac.lengthBeats * 0.95);
                bool autoXfadeIn = false;
                bool autoXfadeOut = false;
                for (size_t otherIdx = 0; otherIdx < clips->size(); ++otherIdx) {
                    if (otherIdx == clipIdx) continue;
                    const auto& oc = (*clips)[otherIdx];
                    if (oc.lengthBeats <= 0.0) continue;
                    const double ocEnd = oc.startBeat + oc.lengthBeats;
                    if (oc.startBeat < ac.startBeat - 1e-6 && ocEnd > ac.startBeat + 1e-6) {
                        const double ov = std::min(ac.lengthBeats * 0.5, ocEnd - ac.startBeat);
                        if (effFadeIn <= 1e-6 && ov > effFadeIn) {
                            effFadeIn = ov;
                            autoXfadeIn = true;
                        }
                    }
                    if (oc.startBeat > ac.startBeat + 1e-6 && oc.startBeat < clipEndBeat - 1e-6) {
                        const double ov = std::min(ac.lengthBeats * 0.5, clipEndBeat - oc.startBeat);
                        if (effFadeOut <= 1e-6 && ov > effFadeOut) {
                            effFadeOut = ov;
                            autoXfadeOut = true;
                        }
                    }
                }
                if (effFadeIn <= 1e-6) effFadeIn = std::min(microFadeBeats, ac.lengthBeats * 0.25);
                if (effFadeOut <= 1e-6) effFadeOut = std::min(microFadeBeats, ac.lengthBeats * 0.25);
                if (effFadeIn + effFadeOut > ac.lengthBeats) {
                    const double k = ac.lengthBeats / (effFadeIn + effFadeOut);
                    effFadeIn *= k;
                    effFadeOut *= k;
                }
                const size_t totalSamples = std::min(ac.left->size(), ac.right->size());
                if (totalSamples < 2) continue;
                const double srRatio = (ac.sampleRate > 0.0) ? ac.sampleRate : transport.sampleRate;
                const float scale = std::clamp(ac.gain, 0.0f, 4.0f) * (1.0f / 32768.0f);
                const int16_t* pL = ac.left->data();
                const int16_t* pR = ac.right->data();

                auto readStereoAtSec = [&](double sec, float& outL, float& outR) noexcept {
                    if (sec < 0.0) { outL = 0.0f; outR = 0.0f; return; }
                    const double pos = sec * srRatio;
                    const size_t idx0 = static_cast<size_t>(pos);
                    if (idx0 + 1 >= totalSamples) { outL = 0.0f; outR = 0.0f; return; }
                    const float frac = static_cast<float>(pos - static_cast<double>(idx0));
                    const float l0 = static_cast<float>(pL[idx0]);
                    const float l1 = static_cast<float>(pL[idx0 + 1]);
                    const float r0 = static_cast<float>(pR[idx0]);
                    const float r1 = static_cast<float>(pR[idx0 + 1]);
                    outL = (l0 + (l1 - l0) * frac);
                    outR = (r0 + (r1 - r0) * frac);
                };

                // 4-point Hermite cubic interpolation for crystal-clear vocal & tonal time/pitch stretching
                auto readStereoCubicAtSec = [&](double sec, float& outL, float& outR) noexcept {
                    if (sec < 0.0) { outL = 0.0f; outR = 0.0f; return; }
                    const double pos = sec * srRatio;
                    const size_t idx1 = static_cast<size_t>(pos);
                    if (idx1 + 1 >= totalSamples) { outL = 0.0f; outR = 0.0f; return; }
                    const float t = static_cast<float>(pos - static_cast<double>(idx1));
                    const size_t idx0 = (idx1 > 0) ? (idx1 - 1) : 0;
                    const size_t idx2 = std::min(totalSamples - 1, idx1 + 1);
                    const size_t idx3 = std::min(totalSamples - 1, idx1 + 2);
                    auto hermite = [](float y0, float y1, float y2, float y3, float x) noexcept -> float {
                        const float c0 = y1;
                        const float c1 = 0.5f * (y2 - y0);
                        const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
                        const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
                        return ((c3 * x + c2) * x + c1) * x + c0;
                    };
                    outL = hermite(static_cast<float>(pL[idx0]), static_cast<float>(pL[idx1]),
                                   static_cast<float>(pL[idx2]), static_cast<float>(pL[idx3]), t);
                    outR = hermite(static_cast<float>(pR[idx0]), static_cast<float>(pR[idx1]),
                                   static_cast<float>(pR[idx2]), static_cast<float>(pR[idx3]), t);
                };

                // RT-safe Waveform Similarity Overlap-Add (WSOLA) cross-correlation search:
                // Finds the candidate origin within +/- searchSec around nominalSec whose waveform
                // maximally correlates with the active grain's continuation at refSec -> zero phase cancellation!
                auto findBestWsolaOrigin = [&](double refSec, double nominalSec, double searchSec) noexcept -> double {
                    if (refSec < 0.0 || nominalSec < 0.0 || totalSamples < 512) return nominalSec;
                    const double refPosD = refSec * srRatio;
                    const double nomPosD = nominalSec * srRatio;
                    // Unity playback fast-path: exact phase lock with zero drift
                    if (std::fabs(nomPosD - refPosD) < 1.5) {
                        return refSec;
                    }
                    const int64_t refIdx = static_cast<int64_t>(std::llround(refPosD));
                    const int64_t nomIdx = static_cast<int64_t>(std::llround(nomPosD));
                    const int64_t totalI = static_cast<int64_t>(totalSamples);
                    const int64_t corrLen = std::clamp<int64_t>(
                        static_cast<int64_t>(0.010 * srRatio), 128, 512);
                    if (refIdx < 0 || refIdx + corrLen >= totalI) return nominalSec;

                    const int64_t searchRad = std::clamp<int64_t>(
                        static_cast<int64_t>(searchSec * srRatio), 64, 720);
                    const int64_t minCand = std::max<int64_t>(0, nomIdx - searchRad);
                    const int64_t maxCand = std::min<int64_t>(totalI - corrLen - 1, nomIdx + searchRad);
                    if (minCand >= maxCand) return nominalSec;

                    // Precompute reference template energy (decimated by 4 for low CPU cost)
                    double refEnergy = 0.0;
                    for (int64_t k = 0; k < corrLen; k += 4) {
                        const float rv = 0.5f * (static_cast<float>(pL[refIdx + k]) + static_cast<float>(pR[refIdx + k]));
                        refEnergy += static_cast<double>(rv * rv);
                    }
                    if (refEnergy < 1.0) return nominalSec;

                    auto evalNcc = [&](int64_t candIdx, int64_t step) noexcept -> double {
                        double dot = 0.0;
                        double candE = 0.0;
                        double refE = 0.0;
                        for (int64_t k = 0; k < corrLen; k += step) {
                            const float rv = 0.5f * (static_cast<float>(pL[refIdx + k]) + static_cast<float>(pR[refIdx + k]));
                            const float cv = 0.5f * (static_cast<float>(pL[candIdx + k]) + static_cast<float>(pR[candIdx + k]));
                            dot += static_cast<double>(rv) * static_cast<double>(cv);
                            candE += static_cast<double>(cv) * static_cast<double>(cv);
                            refE += static_cast<double>(rv) * static_cast<double>(rv);
                        }
                        const double denom = std::sqrt(refE * candE) + 1e-6;
                        const double ncc = dot / denom;
                        const double distFrac = static_cast<double>(std::llabs(candIdx - nomIdx)) /
                            static_cast<double>(std::max<int64_t>(1, searchRad));
                        // Gentle proximity preference so equivalent pitch periods stay close to target Flex position
                        return ncc - 0.035 * distFrac;
                    };

                    int64_t bestCand = std::clamp(nomIdx, minCand, maxCand);
                    double bestScore = -1e9;
                    // Coarse pass (step 4 samples)
                    for (int64_t c = minCand; c <= maxCand; c += 4) {
                        const double sc = evalNcc(c, 4);
                        if (sc > bestScore) {
                            bestScore = sc;
                            bestCand = c;
                        }
                    }
                    // Fine pass around best coarse peak (step 1 sample, decimation 2)
                    const int64_t fineLo = std::max(minCand, bestCand - 4);
                    const int64_t fineHi = std::min(maxCand, bestCand + 4);
                    bestScore = -1e9;
                    for (int64_t c = fineLo; c <= fineHi; ++c) {
                        const double sc = evalNcc(c, 2);
                        if (sc > bestScore) {
                            bestScore = sc;
                            bestCand = c;
                        }
                    }
                    return static_cast<double>(bestCand) / srRatio;
                };

                const double origSecPerBeat = 60.0 / std::clamp(ac.flexOriginalBpm, 40.0, 240.0);
                auto mapRelBeatToSourceSec = [&](double relBeat) noexcept -> double {
                    if (!ac.flexEnabled) {
                        return ac.sourceOffsetSec + relBeat * secPerBeat;
                    }
                    if (ac.flexMarkers.empty()) {
                        return ac.sourceOffsetSec + relBeat * origSecPerBeat;
                    }
                    double prevBeat = 0.0;
                    double prevSec = ac.sourceOffsetSec;
                    for (const auto& mk : ac.flexMarkers) {
                        if (mk.targetBeat <= prevBeat + 1e-6) continue;
                        if (relBeat <= mk.targetBeat) {
                            const double t = (relBeat - prevBeat) / (mk.targetBeat - prevBeat);
                            return prevSec + t * (mk.sourceSec - prevSec);
                        }
                        prevBeat = mk.targetBeat;
                        prevSec = mk.sourceSec;
                    }
                    return prevSec + (relBeat - prevBeat) * origSecPerBeat;
                };

                // FlexSyncMode ordinals: 0=BEAT_SLICE, 1=TONAL_SMOOTH, 2=VOCAL_STUDIO, 3=REPITCH
                const float clampedPitch = std::clamp(ac.flexPitchSemitones, -12.0f, 12.0f);
                const double pitchRate = std::pow(2.0, static_cast<double>(clampedPitch) / 12.0);
                const bool useRepitch = (!ac.flexEnabled) || (ac.flexMode == 3);
                const bool useWsola = ac.flexEnabled && (ac.flexMode == 1 || ac.flexMode == 2);
                const double grainSec = (ac.flexMode == 2) ? 0.044 : ((ac.flexMode == 1) ? 0.064 : 0.032);
                const double wsolaSearchSec = (ac.flexMode == 2) ? 0.012 : 0.010; // +/- 12ms vocal / +/- 10ms tonal
                const double grainBeats = grainSec / std::max(0.05, secPerBeat);
                const double phaseInc = (transport.sampleRate > 0.0)
                    ? (1.0 / (grainSec * transport.sampleRate))
                    : 0.0;

                WsolaSlot* wsolaSlot = nullptr;
                if (useWsola) {
                    ++wsolaUsageCounter_;
                    WsolaSlot* oldestSlot = &wsolaSlots_[0];
                    for (auto& ws : wsolaSlots_) {
                        if (ws.clipKeyL == pL && std::fabs(ws.clipStartBeat - ac.startBeat) < 1e-4) {
                            wsolaSlot = &ws;
                            break;
                        }
                        if (ws.clipKeyL == nullptr && oldestSlot->clipKeyL != nullptr) {
                            oldestSlot = &ws;
                        } else if (ws.lastUsedCounter < oldestSlot->lastUsedCounter && oldestSlot->clipKeyL != nullptr) {
                            oldestSlot = &ws;
                        }
                    }
                    if (!wsolaSlot) {
                        wsolaSlot = oldestSlot;
                        wsolaSlot->reset();
                        wsolaSlot->clipKeyL = pL;
                        wsolaSlot->clipStartBeat = ac.startBeat;
                    }
                    wsolaSlot->lastUsedCounter = wsolaUsageCounter_;
                }

                bool needWsolaReset = transportDiscontinuity;
                for (int32_t i = 0; i < numFrames; ++i) {
                    const double beat = transport.beatPosition + static_cast<double>(i) * beatsPerFrame;
                    if (beat < ac.startBeat || beat >= clipEndBeat) continue;
                    const double relBeat = beat - ac.startBeat;

                    float sL = 0.0f, sR = 0.0f;
                    if (useRepitch) {
                        double srcSec = mapRelBeatToSourceSec(relBeat);
                        if (ac.flexEnabled && std::fabs(clampedPitch) > 0.01f) {
                            srcSec = ac.sourceOffsetSec + (srcSec - ac.sourceOffsetSec) * pitchRate;
                        }
                        readStereoAtSec(srcSec, sL, sR);
                    } else if (useWsola && wsolaSlot != nullptr) {
                        // Cross-Correlated WSOLA (VOCAL_STUDIO & TONAL_SMOOTH):
                        // Phase-coherent Hann overlap-add with +/- 12ms pitch-period correlation lock!
                        const double maxExpectedStep = std::max(0.08, beatsPerFrame * 4.0);
                        if (!wsolaSlot->initialized ||
                            needWsolaReset ||
                            wsolaSlot->flexMode != ac.flexMode ||
                            std::fabs(relBeat - wsolaSlot->lastRelBeat) > maxExpectedStep) {
                            const double srcNow = mapRelBeatToSourceSec(relBeat);
                            wsolaSlot->grainPhase = 0.0;
                            wsolaSlot->originSrcSecA = srcNow;
                            wsolaSlot->originSrcSecB = srcNow;
                            wsolaSlot->prevHalfB = false;
                            wsolaSlot->flexMode = ac.flexMode;
                            wsolaSlot->initialized = true;
                            needWsolaReset = false;
                        } else {
                            wsolaSlot->grainPhase += phaseInc;
                            if (wsolaSlot->grainPhase >= 1.0) {
                                // Grain A wrapped at wA == 0: re-anchor Grain A phase-locked to Grain B's continuation!
                                wsolaSlot->grainPhase -= 1.0;
                                const double pBNow = wsolaSlot->grainPhase + 0.5;
                                const double refSec = wsolaSlot->originSrcSecB + (pBNow * grainSec) * pitchRate;
                                const double targetSec = mapRelBeatToSourceSec(relBeat);
                                const double alignedSec = findBestWsolaOrigin(refSec, targetSec, wsolaSearchSec);
                                wsolaSlot->originSrcSecA = alignedSec - (wsolaSlot->grainPhase * grainSec) * pitchRate;
                                wsolaSlot->prevHalfB = false;
                            } else if (wsolaSlot->grainPhase >= 0.5 && !wsolaSlot->prevHalfB) {
                                // Grain B wrapped at wB == 0: re-anchor Grain B phase-locked to Grain A's continuation!
                                wsolaSlot->prevHalfB = true;
                                const double refSec = wsolaSlot->originSrcSecA + (wsolaSlot->grainPhase * grainSec) * pitchRate;
                                const double targetSec = mapRelBeatToSourceSec(relBeat);
                                const double alignedSec = findBestWsolaOrigin(refSec, targetSec, wsolaSearchSec);
                                const double pBNow = wsolaSlot->grainPhase - 0.5;
                                wsolaSlot->originSrcSecB = alignedSec - (pBNow * grainSec) * pitchRate;
                            }
                        }
                        wsolaSlot->lastRelBeat = relBeat;

                        const double pA = wsolaSlot->grainPhase;
                        const double pB = (pA >= 0.5) ? (pA - 0.5) : (pA + 0.5);
                        const float wA = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(pA)));
                        const float wB = 1.0f - wA;

                        const double secA = wsolaSlot->originSrcSecA + (pA * grainSec) * pitchRate;
                        const double secB = wsolaSlot->originSrcSecB + (pB * grainSec) * pitchRate;

                        float aL = 0.0f, aR = 0.0f, bL = 0.0f, bR = 0.0f;
                        readStereoCubicAtSec(secA, aL, aR);
                        readStereoCubicAtSec(secB, bL, bR);
                        sL = aL * wA + bL * wB;
                        sR = aR * wA + bR * wB;
                    } else {
                        // BEAT_SLICE (mode 0): Stateless short-grain Dual-Grain Hanning Overlap-Add
                        const double playSec = relBeat * secPerBeat;
                        const double pA = std::fmod(std::max(0.0, playSec) / grainSec, 1.0);
                        const double pB = (pA >= 0.5) ? (pA - 0.5) : (pA + 0.5);
                        const float wA = 0.5f * (1.0f - std::cos(kTwoPi * static_cast<float>(pA)));
                        const float wB = 1.0f - wA;

                        const double originBeatA = std::max(0.0, relBeat - pA * grainBeats);
                        const double originBeatB = std::max(0.0, relBeat - pB * grainBeats);
                        const double secA = mapRelBeatToSourceSec(originBeatA) + (pA * grainSec) * pitchRate;
                        const double secB = mapRelBeatToSourceSec(originBeatB) + (pB * grainSec) * pitchRate;

                        float aL = 0.0f, aR = 0.0f, bL = 0.0f, bR = 0.0f;
                        readStereoAtSec(secA, aL, aR);
                        readStereoAtSec(secB, bL, bR);
                        sL = aL * wA + bL * wB;
                        sR = aR * wA + bR * wB;
                    }
                    float fadeGain = 1.0f;
                    if (effFadeIn > 1e-6 && relBeat < effFadeIn) {
                        fadeGain *= evalFadeGain(relBeat / effFadeIn, ac.fadeInCurve, autoXfadeIn);
                    }
                    const double remBeat = ac.lengthBeats - relBeat;
                    if (effFadeOut > 1e-6 && remBeat < effFadeOut) {
                        fadeGain *= evalFadeGain(remBeat / effFadeOut, ac.fadeOutCurve, autoXfadeOut);
                    }
                    const float sampleScale = scale * fadeGain;
                    audio.left[i]  += sL * sampleScale;
                    audio.right[i] += sR * sampleScale;
                }
            }
        }
    }

    const float trim = inputTrim_.load(std::memory_order_relaxed);
    if (trim != 1.f) for (int i=0; i<numFrames; ++i) { audio.left[i] *= trim; audio.right[i] *= trim; }

    // 3c. Process Insert Audio Effects Chain (Slot 0 if FX + Slots 1..N-1)
    for (size_t s = 0; s < devices_.size(); ++s) {
        auto device = std::atomic_load_explicit(&devices_[s], std::memory_order_acquire);
        if (!device || device->isBypassed()) continue;
        if (s == 0 && device->getKind() == NodeKind::Instrument) continue;
        device->process(audio, ctx);
        audio.sanitize();
    }

    // 3d. Fallback RT-safe Stereo SVF Lowpass when Filter Cutoff / Resonance automation is active
    // on a track whose instrument/FX chain has no dedicated filter cutoff/resonance parameter.
    if (useTrackFallbackFilter && numFrames > 0) {
        const float sr = static_cast<float>(std::max(8000.0, transport.sampleRate));
        const float fc = std::clamp(40.0f * std::pow(450.0f, fallbackCutoffNorm), 40.0f, std::min(18000.0f, sr * 0.44f));
        const float g = std::tan(3.1415926535f * fc / sr);
        const float k = std::clamp(2.0f - 1.85f * fallbackResoNorm, 0.12f, 2.0f);
        const float a1 = 1.0f / (1.0f + g * (g + k));
        const float a2 = g * a1;
        const float a3 = g * a2;
        for (int32_t i = 0; i < numFrames; ++i) {
            const float v0L = audio.left[i];
            const float v3L = v0L - autoSvfIc2L_;
            const float v1L = a1 * autoSvfIc1L_ + a2 * v3L;
            const float v2L = autoSvfIc2L_ + a2 * autoSvfIc1L_ + a3 * v3L;
            autoSvfIc1L_ = 2.0f * v1L - autoSvfIc1L_;
            autoSvfIc2L_ = 2.0f * v2L - autoSvfIc2L_;
            audio.left[i] = v2L;

            const float v0R = audio.right[i];
            const float v3R = v0R - autoSvfIc2R_;
            const float v1R = a1 * autoSvfIc1R_ + a2 * v3R;
            const float v2R = autoSvfIc2R_ + a2 * autoSvfIc1R_ + a3 * v3R;
            autoSvfIc1R_ = 2.0f * v1R - autoSvfIc1R_;
            autoSvfIc2R_ = 2.0f * v2R - autoSvfIc2R_;
            audio.right[i] = v2R;
        }
        audio.sanitize();
    } else {
        autoSvfIc1L_ = autoSvfIc2L_ = 0.0f;
        autoSvfIc1R_ = autoSvfIc2R_ = 0.0f;
    }

    // 4. Compute mixer target gains (equal-power pan + mute/solo + Clip Gain / Pan / Send automation)
    float autoVal = 0.5f;
    float clipGainMult = 1.0f;
    if (transport.playing && trackAuto &&
        trackAuto->sampleLane(TrackAutomationSet::kClipGain, transport.beatPosition, autoVal)) {
        clipGainMult = std::clamp(autoVal * 2.0f, 0.0f, 2.0f);
    }
    float effectivePan = pan_.load(std::memory_order_relaxed);
    if (transport.playing && trackAuto &&
        trackAuto->sampleLane(TrackAutomationSet::kPan, transport.beatPosition, autoVal)) {
        effectivePan = std::clamp(autoVal * 2.0f - 1.0f, -1.0f, 1.0f);
    }
    float panL = 1.0f;
    float panR = 1.0f;
    if(panLane_ && transport.playing)effectivePan=panLane_->read(transport.beatPosition,effectivePan);
    computeEqualPowerPan(effectivePan, panL, panR);
    const float manual = volume_.load(std::memory_order_relaxed);
    const float fader = faderLane_ && transport.playing ? faderLane_->read(transport.beatPosition,manual) : manual;
    const float vol = audible ? (fader * clipGainMult) : 0.0f;
    cachedTargetGainL_ = vol * panL;
    cachedTargetGainR_ = vol * panR;

    float sendA = (kMaxReturnBuses > 0) ? sendLevels_[0].load(std::memory_order_relaxed) : 0.0f;
    float sendB = (kMaxReturnBuses > 1) ? sendLevels_[1].load(std::memory_order_relaxed) : 0.0f;
    if (transport.playing && trackAuto) {
        if (kMaxReturnBuses > 0 &&
            trackAuto->sampleLane(TrackAutomationSet::kSendDelay, transport.beatPosition, autoVal)) {
            sendA = std::clamp(autoVal, 0.0f, 1.0f);
        }
        if (kMaxReturnBuses > 1 &&
            trackAuto->sampleLane(TrackAutomationSet::kSendReverb, transport.beatPosition, autoVal)) {
            sendB = std::clamp(autoVal, 0.0f, 1.0f);
        }
    }
    cachedSendA_ = sendA;
    cachedSendB_ = sendB;
}

void Track::mixToBuses(int32_t numFrames,
                       StereoBufferView& masterBus,
                       StereoBufferView* returnBuses,
                       int32_t numReturnBuses) noexcept {
    if (lastBlockSkipped_ || numFrames <= 0) {
        return;
    }

    StereoBufferView audio = scratchAudio_.view(numFrames);
    const float targetGainL = cachedTargetGainL_;
    const float targetGainR = cachedTargetGainR_;
    const float sendA = (numReturnBuses > 0 && returnBuses) ? cachedSendA_ : 0.0f;
    const float sendB = (numReturnBuses > 1 && returnBuses) ? cachedSendB_ : 0.0f;

    // 5. Apply smoothed gain, compute post-fader meters, mix into Master & Sends
    const float smoothCoeff = 0.015f;
    float peakL = 0.0f, peakR = 0.0f;
    float sumSqL = 0.0f, sumSqR = 0.0f;

    for (int32_t i = 0; i < numFrames; ++i) {
        smoothedGainL_ += (targetGainL - smoothedGainL_) * smoothCoeff;
        smoothedGainR_ += (targetGainR - smoothedGainR_) * smoothCoeff;

        const float outL = audio.left[i] * smoothedGainL_;
        const float outR = audio.right[i] * smoothedGainR_;

        masterBus.left[i]  += outL;
        masterBus.right[i] += outR;

        if (sendA > 1e-4f) {
            returnBuses[0].left[i]  += outL * sendA;
            returnBuses[0].right[i] += outR * sendA;
        }
        if (sendB > 1e-4f) {
            returnBuses[1].left[i]  += outL * sendB;
            returnBuses[1].right[i] += outR * sendB;
        }

        const float aL = std::fabs(outL);
        const float aR = std::fabs(outR);
        if (aL > peakL) peakL = aL;
        if (aR > peakR) peakR = aR;
        sumSqL += outL * outL;
        sumSqR += outR * outR;
    }

    const float invN = (numFrames > 0) ? (1.0f / static_cast<float>(numFrames)) : 0.0f;
    meterPeakL_.store(peakL, std::memory_order_relaxed);
    meterPeakR_.store(peakR, std::memory_order_relaxed);
    meterRmsL_.store(std::sqrt(sumSqL * invN), std::memory_order_relaxed);
    meterRmsR_.store(std::sqrt(sumSqR * invN), std::memory_order_relaxed);
}

void Track::processBlock(const TransportSnapshot& transport,
                         const TransportClock& clock,
                         int32_t numFrames,
                         bool anyTrackSoloed,
                         bool transportDiscontinuity,
                         const MidiEventBuffer* liveMidiIn,
                         StereoBufferView& masterBus,
                         StereoBufferView* returnBuses,
                         int32_t numReturnBuses) noexcept {
    processDspOnly(transport, clock, numFrames, anyTrackSoloed, transportDiscontinuity, liveMidiIn);
    mixToBuses(numFrames, masterBus, returnBuses, numReturnBuses);
}

} // namespace irideswave
