#include "RemoteBridgeNode.h"

#include <arpa/inet.h>
#include <netdb.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>

namespace irideswave::android {

namespace {

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char c : s) {
        switch (c) {
            case '\"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default: out.push_back(c); break;
        }
    }
    return out;
}

// Lightweight parser for server CreateSessionResp line-based metadata payload:
// Line 0: OK|<sessionId>|<isInstrument 0/1>|<displayName>
// Line 1..N: P|<id>|<min>|<max>|<default>|<value>|<group>|<name>
bool parseCreateSessionPayload(
    const std::string& text,
    uint16_t& outSessionId,
    bool& outIsInstrument,
    std::string& outName,
    std::vector<ParameterDescriptor>& outParams,
    std::vector<float>& outValues,
    std::string* outError
) {
    outParams.clear();
    outValues.clear();
    size_t pos = 0;
    int lineNum = 0;
    while (pos < text.size()) {
        size_t nl = text.find('\n', pos);
        if (nl == std::string::npos) nl = text.size();
        std::string line = text.substr(pos, nl - pos);
        if (!line.empty() && line.back() == '\r') line.pop_back();
        pos = nl + 1;
        if (line.empty()) continue;

        auto splitTabs = [](const std::string& s, char sep) {
            std::vector<std::string> parts;
            size_t start = 0;
            while (start <= s.size()) {
                size_t idx = s.find(sep, start);
                if (idx == std::string::npos) {
                    parts.push_back(s.substr(start));
                    break;
                }
                parts.push_back(s.substr(start, idx - start));
                start = idx + 1;
            }
            return parts;
        };

        auto cols = splitTabs(line, '\t');
        if (lineNum == 0) {
            if (cols.size() < 4 || cols[0] != "OK") {
                if (outError) *outError = line;
                return false;
            }
            outSessionId = static_cast<uint16_t>(std::atoi(cols[1].c_str()));
            outIsInstrument = (cols[2] == "1");
            outName = cols[3];
        } else if (cols.size() >= 8 && cols[0] == "P") {
            ParameterDescriptor d;
            d.id = std::atoi(cols[1].c_str());
            d.minValue = std::strtof(cols[2].c_str(), nullptr);
            d.maxValue = std::strtof(cols[3].c_str(), nullptr);
            if (d.maxValue <= d.minValue) d.maxValue = d.minValue + 1.0f;
            d.defaultValue = std::clamp(std::strtof(cols[4].c_str(), nullptr), d.minValue, d.maxValue);
            const float cur = std::clamp(std::strtof(cols[5].c_str(), nullptr), d.minValue, d.maxValue);
            d.group = cols[6];
            d.name = cols[7];
            outParams.push_back(std::move(d));
            outValues.push_back(cur);
        }
        ++lineNum;
    }
    return lineNum > 0;
}

} // namespace

RemoteBridgeNode::RemoteBridgeNode() {
    scratchTx_.reserve(32768);
    scratchRx_.reserve(32768);
    syncOutInterleaved_.reserve(static_cast<size_t>(kMaxBlockFrames) * 2);
}

RemoteBridgeNode::~RemoteBridgeNode() {
    release();
}

void RemoteBridgeNode::closeSocket() {
    std::lock_guard<std::mutex> lock(sockMutex_);
    if (sockFd_ >= 0) {
        ::shutdown(sockFd_, SHUT_RDWR);
        ::close(sockFd_);
        sockFd_ = -1;
    }
}

bool RemoteBridgeNode::sendAll(const uint8_t* data, size_t len) {
    if (sockFd_ < 0) return false;
    size_t sent = 0;
    while (sent < len) {
        const ssize_t n = ::send(sockFd_, data + sent, len - sent, MSG_NOSIGNAL);
        if (n <= 0) return false;
        sent += static_cast<size_t>(n);
    }
    return true;
}

bool RemoteBridgeNode::recvAll(uint8_t* data, size_t len) {
    if (sockFd_ < 0) return false;
    size_t got = 0;
    while (got < len) {
        const ssize_t n = ::recv(sockFd_, data + got, len - got, 0);
        if (n <= 0) return false;
        got += static_cast<size_t>(n);
    }
    return true;
}

bool RemoteBridgeNode::sendFrame(bridge::MsgType type, uint16_t sessionId, const void* payload, uint32_t payloadSize) {
    uint8_t hdr[12];
    bridge::FrameHeader h;
    h.type = static_cast<uint8_t>(type);
    h.sessionId = sessionId;
    h.payloadSize = payloadSize;
    bridge::encodeHeader(h, hdr);
    if (!sendAll(hdr, 12)) return false;
    if (payloadSize > 0 && payload) {
        if (!sendAll(reinterpret_cast<const uint8_t*>(payload), payloadSize)) return false;
    }
    return true;
}

bool RemoteBridgeNode::recvFrame(bridge::FrameHeader& outHeader, std::vector<uint8_t>& outPayload) {
    uint8_t hdr[12];
    if (!recvAll(hdr, 12)) return false;
    if (!bridge::decodeHeader(hdr, outHeader)) return false;
    outPayload.resize(outHeader.payloadSize);
    if (outHeader.payloadSize > 0) {
        if (!recvAll(outPayload.data(), outHeader.payloadSize)) return false;
    }
    return true;
}

bool RemoteBridgeNode::connect(
    const std::string& host,
    int32_t port,
    const std::string& remotePluginId,
    bool isInstrument,
    double sampleRate,
    int32_t maxBlockFrames,
    bool offlineSync,
    std::string* outError
) {
    release();

    host_ = host;
    port_ = port > 0 ? port : bridge::kDefaultBridgeTcpPort;
    pluginId_ = remotePluginId;
    kind_ = isInstrument ? NodeKind::Instrument : NodeKind::AudioEffect;
    sampleRate_ = sampleRate > 8000.0 ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp(maxBlockFrames, 64, kMaxBlockFrames);
    offlineSync_ = offlineSync;

    struct addrinfo hints{};
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;
    struct addrinfo* res = nullptr;
    const std::string portStr = std::to_string(port_);
    const int gai = ::getaddrinfo(host_.c_str(), portStr.c_str(), &hints, &res);
    if (gai != 0 || !res) {
        if (outError) *outError = "Cannot resolve host: " + host_;
        return false;
    }

    int fd = -1;
    for (auto* p = res; p != nullptr; p = p->ai_next) {
        fd = ::socket(p->ai_family, p->ai_socktype, p->ai_protocol);
        if (fd < 0) continue;

        struct timeval tv{};
        tv.tv_sec = offlineSync_ ? 15 : 8;
        tv.tv_usec = 0;
        ::setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
        ::setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv));

        int one = 1;
        ::setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));

        if (::connect(fd, p->ai_addr, p->ai_addrlen) == 0) {
            break;
        }
        ::close(fd);
        fd = -1;
    }
    ::freeaddrinfo(res);

    if (fd < 0) {
        if (outError) *outError = "Failed to connect to " + host_ + ":" + portStr;
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(sockMutex_);
        sockFd_ = fd;
    }

    // Send CreateSessionReq: tab-delimited "<pluginId>\t<sampleRate>\t<maxFrames>"
    // Always request kMaxBlockFrames so coalesced batches up to 2048 frames never truncate.
    const std::string req = remotePluginId + "\t" + std::to_string(static_cast<int>(sampleRate_)) +
                            "\t" + std::to_string(kMaxBlockFrames);
    if (!sendFrame(bridge::MsgType::CreateSessionReq, 0, req.data(), static_cast<uint32_t>(req.size()))) {
        if (outError) *outError = "Failed to send CreateSessionReq";
        closeSocket();
        return false;
    }

    bridge::FrameHeader respHdr{};
    std::vector<uint8_t> respPayload;
    if (!recvFrame(respHdr, respPayload)) {
        if (outError) *outError = "No response from PC Bridge Server";
        closeSocket();
        return false;
    }

    const std::string respText(reinterpret_cast<const char*>(respPayload.data()), respPayload.size());
    if (respHdr.type != static_cast<uint8_t>(bridge::MsgType::CreateSessionResp)) {
        if (outError) *outError = respText.empty() ? "PC Bridge refused plugin session" : respText;
        closeSocket();
        return false;
    }

    uint16_t sid = 0;
    bool resolvedInst = isInstrument;
    std::string resolvedName = remotePluginId;
    std::vector<ParameterDescriptor> descs;
    std::vector<float> vals;
    if (!parseCreateSessionPayload(respText, sid, resolvedInst, resolvedName, descs, vals, outError)) {
        closeSocket();
        return false;
    }

    sessionId_ = sid;
    kind_ = resolvedInst ? NodeKind::Instrument : NodeKind::AudioEffect;
    displayName_ = resolvedName.empty() ? remotePluginId : resolvedName;
    params_.clear();
    params_.reserve(descs.size());
    for (size_t i = 0; i < descs.size(); ++i) {
        auto slot = std::make_unique<ParamSlot>();
        slot->desc = std::move(descs[i]);
        slot->value.store(vals[i], std::memory_order_relaxed);
        params_.push_back(std::move(slot));
    }

    pcmWritePos_.store(0, std::memory_order_relaxed);
    pcmReadPos_.store(0, std::memory_order_relaxed);
    outgoingBlocks_.clear();
    pendingMidi_.clear();
    activeNotes_.fill(false);
    activeNoteChannels_.fill(0);
    pendingAllNotesOff_.store(false, std::memory_order_relaxed);
    pendingResetFlush_.store(false, std::memory_order_relaxed);
    currentBatchFrames_.store(512, std::memory_order_relaxed);
    lastRttUs_.store(0, std::memory_order_relaxed);
    primed_ = false;
    fadeInRemaining_ = 0;
    fadeOutRemaining_ = 0;
    fadeOutStartL_ = 0.0f;
    fadeOutStartR_ = 0.0f;
    lastSampleL_ = 0.0f;
    lastSampleR_ = 0.0f;
    connected_.store(true, std::memory_order_release);

    if (!offlineSync_) {
        // 2500ms live timeout prevents spurious disconnects during sample-streaming VST3 initial load
        struct timeval liveTv{};
        liveTv.tv_sec = 2;
        liveTv.tv_usec = 500000; // 2500ms
        ::setsockopt(sockFd_, SOL_SOCKET, SO_RCVTIMEO, &liveTv, sizeof(liveTv));
        ::setsockopt(sockFd_, SOL_SOCKET, SO_SNDTIMEO, &liveTv, sizeof(liveTv));

        stopWorker_.store(false, std::memory_order_release);
        workerThread_ = std::thread(&RemoteBridgeNode::workerLoop, this);
    }

    (void)jsonEscape;
    return true;
}

bool RemoteBridgeNode::openRemoteGui() {
    if (!connected_.load(std::memory_order_acquire)) return false;
    if (offlineSync_) return false;
    guiRequestPending_.store(true, std::memory_order_release);
    wakeCv_.notify_one();
    return true;
}

void RemoteBridgeNode::prepare(double sampleRate, int32_t maxBlockFrames) {
    sampleRate_ = sampleRate > 8000.0 ? sampleRate : kDefaultSampleRate;
    maxBlockFrames_ = std::clamp(maxBlockFrames, 64, kMaxBlockFrames);
    latencySamples_.store(offlineSync_ ? 0 : maxBlockFrames_ * 2, std::memory_order_relaxed);
}

void RemoteBridgeNode::reset() noexcept {
    pendingAllNotesOff_.store(true, std::memory_order_release);
    pendingResetFlush_.store(true, std::memory_order_release);
    if (!offlineSync_) {
        wakeCv_.notify_one();
    }
}

void RemoteBridgeNode::release() {
    connected_.store(false, std::memory_order_release);
    stopWorker_.store(true, std::memory_order_release);
    wakeCv_.notify_all();
    if (workerThread_.joinable()) {
        workerThread_.join();
    }
    if (sockFd_ >= 0 && sessionId_ > 0) {
        sendFrame(bridge::MsgType::DestroySessionReq, sessionId_, nullptr, 0);
    }
    closeSocket();
    sessionId_ = 0;
    params_.clear();
}

ParameterDescriptor RemoteBridgeNode::getParameterDescriptor(int32_t index) const {
    if (index < 0 || static_cast<size_t>(index) >= params_.size()) return {};
    return params_[static_cast<size_t>(index)]->desc;
}

void RemoteBridgeNode::setParameter(int32_t paramId, float value) noexcept {
    if (paramId < 0 || static_cast<size_t>(paramId) >= params_.size()) return;
    auto& slot = *params_[static_cast<size_t>(paramId)];
    const float clamped = std::clamp(value, slot.desc.minValue, slot.desc.maxValue);
    slot.value.store(clamped, std::memory_order_relaxed);
    pendingParams_.push(PendingParam{paramId, clamped});
    if (!offlineSync_) {
        wakeCv_.notify_one();
    }
}

float RemoteBridgeNode::getParameter(int32_t paramId) const noexcept {
    if (paramId < 0 || static_cast<size_t>(paramId) >= params_.size()) return 0.0f;
    return params_[static_cast<size_t>(paramId)]->value.load(std::memory_order_relaxed);
}

void RemoteBridgeNode::appendAllNotesOffEvents(std::vector<bridge::WireMidiEvent>& outMidi) {
    // CC 64 = 0 (Sustain Off), CC 123 = 0 (All Notes Off), CC 120 = 0 (All Sound Off)
    auto pushCc = [&](uint8_t ch, uint8_t ccNum) {
        if (outMidi.size() < static_cast<size_t>(kMaxBlockMidiEvents)) {
            bridge::WireMidiEvent ev{};
            ev.sampleOffset = 0;
            ev.status = static_cast<uint8_t>(0xB0u | (ch & 0x0Fu));
            ev.data1 = ccNum;
            ev.data2 = 0;
            outMidi.push_back(ev);
        }
    };
    pushCc(0, 64);
    pushCc(0, 123);
    pushCc(0, 120);

    // Explicit NoteOff for every active pitch so plugins that ignore CC 123/120 release cleanly
    for (size_t pitch = 0; pitch < activeNotes_.size(); ++pitch) {
        if (activeNotes_[pitch]) {
            if (outMidi.size() < static_cast<size_t>(kMaxBlockMidiEvents)) {
                bridge::WireMidiEvent ev{};
                ev.sampleOffset = 0;
                ev.status = static_cast<uint8_t>(0x80u | (activeNoteChannels_[pitch] & 0x0Fu));
                ev.data1 = static_cast<uint8_t>(pitch);
                ev.data2 = 0;
                outMidi.push_back(ev);
            }
            activeNotes_[pitch] = false;
        }
    }
}

void RemoteBridgeNode::trackSentMidiEvents(const bridge::WireMidiEvent* events, size_t count) {
    if (!events || count == 0) return;
    for (size_t i = 0; i < count; ++i) {
        const auto& ev = events[i];
        const uint8_t st = ev.status & 0xF0u;
        const uint8_t ch = ev.status & 0x0Fu;
        const uint8_t d1 = ev.data1 & 0x7Fu;
        if (st == 0x90u && ev.data2 > 0) {
            activeNotes_[d1] = true;
            activeNoteChannels_[d1] = ch;
        } else if (st == 0x80u || (st == 0x90u && ev.data2 == 0)) {
            activeNotes_[d1] = false;
        } else if (st == 0xB0u && (d1 == 120 || d1 == 123)) {
            activeNotes_.fill(false);
        }
    }
}

bool RemoteBridgeNode::processBatchSync(
    uint32_t numFrames,
    float sampleRate,
    uint8_t hasDryAudio,
    uint8_t transportPlaying,
    const bridge::WireMidiEvent* midiEvents,
    uint16_t midiCount,
    const float* dryInterleaved,
    std::vector<float>& outInterleaved
) {
    if (!connected_.load(std::memory_order_acquire) || sockFd_ < 0) return false;

    // Drain any pending param changes first
    PendingParam pp{};
    while (pendingParams_.pop(pp)) {
        bridge::WireSetParamPayload wp{static_cast<uint32_t>(pp.paramId), pp.value};
        if (!sendFrame(bridge::MsgType::SetParamReq, sessionId_, &wp, sizeof(wp))) {
            connected_.store(false, std::memory_order_release);
            return false;
        }
    }

    // Handle optional remote PC GUI open request
    if (guiRequestPending_.exchange(false, std::memory_order_acq_rel)) {
        sendFrame(bridge::MsgType::OpenGuiReq, sessionId_, nullptr, 0);
        bridge::FrameHeader gh{};
        std::vector<uint8_t> gp;
        recvFrame(gh, gp);
    }

    bridge::WireProcessReqHeader rh{};
    rh.seq = ++seqCounter_;
    rh.sampleRate = sampleRate;
    rh.numFrames = numFrames;
    rh.midiCount = midiCount;
    rh.hasDryAudio = hasDryAudio;
    rh.transportPlaying = transportPlaying;

    const size_t midiBytes = static_cast<size_t>(midiCount) * sizeof(bridge::WireMidiEvent);
    const size_t dryBytes = hasDryAudio ? (static_cast<size_t>(numFrames) * 2 * sizeof(float)) : 0;
    const size_t totalPayload = sizeof(rh) + midiBytes + dryBytes;

    scratchTx_.resize(totalPayload);
    uint8_t* ptr = scratchTx_.data();
    std::memcpy(ptr, &rh, sizeof(rh));
    ptr += sizeof(rh);
    if (midiBytes > 0 && midiEvents) {
        std::memcpy(ptr, midiEvents, midiBytes);
        ptr += midiBytes;
    }
    if (dryBytes > 0 && dryInterleaved) {
        std::memcpy(ptr, dryInterleaved, dryBytes);
    }

    const auto t0 = std::chrono::steady_clock::now();
    if (!sendFrame(bridge::MsgType::ProcessBlockReq, sessionId_, scratchTx_.data(), static_cast<uint32_t>(totalPayload))) {
        connected_.store(false, std::memory_order_release);
        return false;
    }

    bridge::FrameHeader respHdr{};
    if (!recvFrame(respHdr, scratchRx_)) {
        connected_.store(false, std::memory_order_release);
        return false;
    }
    const auto t1 = std::chrono::steady_clock::now();
    const auto rttUs = std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count();
    lastRttUs_.store(static_cast<int32_t>(std::clamp<int64_t>(rttUs, 0, 1000000)), std::memory_order_relaxed);

    if (respHdr.type != static_cast<uint8_t>(bridge::MsgType::ProcessBlockResp) ||
        scratchRx_.size() < sizeof(bridge::WireProcessRespHeader)) {
        return false;
    }

    bridge::WireProcessRespHeader prh{};
    std::memcpy(&prh, scratchRx_.data(), sizeof(prh));
    const size_t expectedSamples = static_cast<size_t>(prh.numFrames) * 2;
    const size_t expectedAudioBytes = expectedSamples * sizeof(float);
    if (scratchRx_.size() < sizeof(prh) + expectedAudioBytes) return false;

    outInterleaved.resize(expectedSamples);
    if (expectedAudioBytes > 0) {
        std::memcpy(outInterleaved.data(), scratchRx_.data() + sizeof(prh), expectedAudioBytes);
    }
    return true;
}

bool RemoteBridgeNode::processBlockSync(const OutgoingBlock& blk, std::vector<float>& outInterleaved) {
    if (pendingAllNotesOff_.exchange(false, std::memory_order_acq_rel)) {
        std::vector<bridge::WireMidiEvent> merged;
        merged.reserve(static_cast<size_t>(kMaxBlockMidiEvents));
        appendAllNotesOffEvents(merged);
        bridge::WireMidiEvent pm{};
        while (merged.size() < static_cast<size_t>(kMaxBlockMidiEvents) && pendingMidi_.pop(pm)) {
            pm.sampleOffset = 0;
            merged.push_back(pm);
        }
        for (uint16_t i = 0; i < blk.midiCount && merged.size() < static_cast<size_t>(kMaxBlockMidiEvents); ++i) {
            merged.push_back(blk.midi[i]);
        }
        trackSentMidiEvents(merged.data(), merged.size());
        return processBatchSync(
            blk.numFrames, blk.sampleRate, blk.hasDryAudio, blk.transportPlaying,
            merged.data(), static_cast<uint16_t>(merged.size()),
            blk.hasDryAudio ? blk.dryInterleaved.data() : nullptr,
            outInterleaved
        );
    }
    trackSentMidiEvents(blk.midi.data(), blk.midiCount);
    return processBatchSync(
        blk.numFrames, blk.sampleRate, blk.hasDryAudio, blk.transportPlaying,
        blk.midi.data(), blk.midiCount,
        blk.hasDryAudio ? blk.dryInterleaved.data() : nullptr,
        outInterleaved
    );
}

void RemoteBridgeNode::workerLoop() {
    std::vector<float> wetBuf;
    wetBuf.reserve(static_cast<size_t>(kMaxBlockFrames) * 2);

    std::vector<bridge::WireMidiEvent> batchMidi;
    batchMidi.reserve(static_cast<size_t>(kMaxBlockMidiEvents));
    std::vector<float> batchDry;
    batchDry.reserve(static_cast<size_t>(kMaxBlockFrames) * 2);

    auto popBlk = std::make_unique<OutgoingBlock>();
    auto carryover = std::make_unique<OutgoingBlock>();
    bool hasCarryover = false;
    double smoothedRttUs = 0.0;

    auto computeTargetBatchFrames = [&]() -> int32_t {
        const int32_t rtt = (smoothedRttUs > 0.0)
            ? static_cast<int32_t>(smoothedRttUs)
            : lastRttUs_.load(std::memory_order_relaxed);
        int32_t target = kMaxBlockFrames;
        if (rtt < 4000) {
            target = 512;
        } else if (rtt < 12000) {
            target = 1024;
        } else {
            target = kMaxBlockFrames;
        }
        currentBatchFrames_.store(target, std::memory_order_relaxed);
        return target;
    };

    auto popNextBlock = [&](OutgoingBlock& dst) -> bool {
        if (hasCarryover) {
            dst = *carryover;
            hasCarryover = false;
            return true;
        }
        return outgoingBlocks_.pop(dst);
    };

    while (!stopWorker_.load(std::memory_order_acquire) && connected_.load(std::memory_order_acquire)) {
        const int32_t targetBatchFrames = computeTargetBatchFrames();
        const int32_t effectiveRttUs = (smoothedRttUs > 0.0)
            ? static_cast<int32_t>(smoothedRttUs)
            : lastRttUs_.load(std::memory_order_relaxed);
        const bool lowRttLink = (effectiveRttUs < 4000);

        bool hasWork = popNextBlock(*popBlk);
        if (!hasWork) {
            // Immediate All-Notes-Off / lossless MIDI delivery even if audio blocks paused
            const bool needAno = pendingAllNotesOff_.exchange(false, std::memory_order_acq_rel);
            const bool hasExtraMidi = !pendingMidi_.empty();
            if (needAno || hasExtraMidi) {
                batchMidi.clear();
                if (needAno) {
                    appendAllNotesOffEvents(batchMidi);
                }
                bridge::WireMidiEvent pm{};
                while (batchMidi.size() < static_cast<size_t>(kMaxBlockMidiEvents) && pendingMidi_.pop(pm)) {
                    pm.sampleOffset = 0;
                    batchMidi.push_back(pm);
                }
                trackSentMidiEvents(batchMidi.data(), batchMidi.size());
                if (!processBatchSync(256, static_cast<float>(sampleRate_), 0, 0,
                                      batchMidi.data(), static_cast<uint16_t>(batchMidi.size()),
                                      nullptr, wetBuf)) {
                    break;
                }
                continue;
            }

            // Check if only param or GUI updates are waiting
            if (guiRequestPending_.exchange(false, std::memory_order_acq_rel)) {
                sendFrame(bridge::MsgType::OpenGuiReq, sessionId_, nullptr, 0);
                bridge::FrameHeader gh{};
                std::vector<uint8_t> gp;
                recvFrame(gh, gp);
                continue;
            }
            PendingParam pp{};
            bool sentParam = false;
            while (pendingParams_.pop(pp)) {
                bridge::WireSetParamPayload wp{static_cast<uint32_t>(pp.paramId), pp.value};
                if (!sendFrame(bridge::MsgType::SetParamReq, sessionId_, &wp, sizeof(wp))) {
                    connected_.store(false, std::memory_order_release);
                    return;
                }
                sentParam = true;
            }
            if (sentParam) continue;

            std::unique_lock<std::mutex> lk(wakeMutex_);
            wakeCv_.wait_for(lk, std::chrono::milliseconds(4));
            continue;
        }

        // Start a coalesced batch from the first popped block
        batchMidi.clear();
        batchDry.clear();
        uint32_t batchFrames = 0;
        const float batchSampleRate = popBlk->sampleRate;
        const uint8_t batchHasDry = popBlk->hasDryAudio;
        uint8_t batchPlaying = popBlk->transportPlaying;
        bool sawLiveMidi = false;

        if (pendingAllNotesOff_.exchange(false, std::memory_order_acq_rel)) {
            appendAllNotesOffEvents(batchMidi);
        }

        // Drain lossless overflow MIDI queue at offset 0 before block events
        {
            bridge::WireMidiEvent pm{};
            while (batchMidi.size() < static_cast<size_t>(kMaxBlockMidiEvents) && pendingMidi_.pop(pm)) {
                pm.sampleOffset = 0;
                batchMidi.push_back(pm);
                sawLiveMidi = true;
            }
        }

        auto appendBlockToBatch = [&](const OutgoingBlock& b) {
            const uint32_t bFrames = std::clamp<uint32_t>(b.numFrames, 1u, static_cast<uint32_t>(kMaxBlockFrames));
            for (uint16_t i = 0; i < b.midiCount; ++i) {
                bridge::WireMidiEvent ev = b.midi[i];
                const uint32_t localOff = std::min<uint32_t>(ev.sampleOffset, bFrames - 1u);
                ev.sampleOffset = batchFrames + localOff;
                if (batchMidi.size() < static_cast<size_t>(kMaxBlockMidiEvents)) {
                    batchMidi.push_back(ev);
                } else {
                    // Never drop MIDI even under heavy event bursts: re-queue for immediate next batch
                    ev.sampleOffset = 0;
                    pendingMidi_.push(ev);
                }
                sawLiveMidi = true;
            }
            if (batchHasDry) {
                const size_t prevSamples = static_cast<size_t>(batchFrames) * 2;
                const size_t addSamples = static_cast<size_t>(bFrames) * 2;
                batchDry.resize(prevSamples + addSamples, 0.0f);
                if (b.hasDryAudio) {
                    std::memcpy(batchDry.data() + prevSamples, b.dryInterleaved.data(), addSamples * sizeof(float));
                }
            }
            batchPlaying = static_cast<uint8_t>(batchPlaying | b.transportPlaying);
            batchFrames += bFrames;
        };

        appendBlockToBatch(*popBlk);

        // Coalesce additional queued blocks up to adaptive targetBatchFrames (max kMaxBlockFrames = 2048)
        auto drainAvailableBlocks = [&]() {
            while (batchFrames < static_cast<uint32_t>(targetBatchFrames) && !hasCarryover) {
                if (!outgoingBlocks_.pop(*popBlk)) break;
                if (batchFrames + popBlk->numFrames > static_cast<uint32_t>(kMaxBlockFrames) ||
                    batchMidi.size() + popBlk->midiCount > static_cast<size_t>(kMaxBlockMidiEvents)) {
                    *carryover = *popBlk;
                    hasCarryover = true;
                    break;
                }
                appendBlockToBatch(*popBlk);
            }
        };

        drainAvailableBlocks();

        // Wait briefly (up to 6ms) to gather enough frames for our target batch size,
        // unless live MIDI just arrived on a low-RTT USB-C / fast LAN link.
        if (batchFrames < static_cast<uint32_t>(targetBatchFrames) &&
            !hasCarryover &&
            !(sawLiveMidi && lowRttLink) &&
            !pendingAllNotesOff_.load(std::memory_order_acquire)) {
            const auto coalesceDeadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(6);
            while (batchFrames < static_cast<uint32_t>(targetBatchFrames) &&
                   !hasCarryover &&
                   !stopWorker_.load(std::memory_order_acquire) &&
                   connected_.load(std::memory_order_acquire)) {
                const auto now = std::chrono::steady_clock::now();
                if (now >= coalesceDeadline) break;
                const auto rem = std::chrono::duration_cast<std::chrono::milliseconds>(coalesceDeadline - now);
                {
                    std::unique_lock<std::mutex> lk(wakeMutex_);
                    wakeCv_.wait_for(lk, std::min<std::chrono::milliseconds>(rem, std::chrono::milliseconds(2)));
                }
                drainAvailableBlocks();
                if (sawLiveMidi && lowRttLink) break;
                if (pendingAllNotesOff_.load(std::memory_order_acquire)) break;
            }
        }

        trackSentMidiEvents(batchMidi.data(), batchMidi.size());

        if (!processBatchSync(
                batchFrames,
                batchSampleRate,
                batchHasDry,
                batchPlaying,
                batchMidi.data(),
                static_cast<uint16_t>(batchMidi.size()),
                batchHasDry ? batchDry.data() : nullptr,
                wetBuf)) {
            break;
        }

        // Smooth RTT estimate so adaptive batch sizing stays rock-steady
        const double latestRtt = static_cast<double>(lastRttUs_.load(std::memory_order_relaxed));
        if (smoothedRttUs <= 0.0) {
            smoothedRttUs = latestRtt;
        } else {
            smoothedRttUs = smoothedRttUs * 0.7 + latestRtt * 0.3;
        }
        computeTargetBatchFrames();

        // Write returned interleaved stereo samples into lock-free ring buffer
        const size_t nSamples = wetBuf.size();
        size_t w = pcmWritePos_.load(std::memory_order_relaxed);
        const size_t r = pcmReadPos_.load(std::memory_order_acquire);
        const size_t used = w - r;
        const size_t freeSpace = (used < kOutRingCapacitySamples) ? (kOutRingCapacitySamples - used) : 0;
        const size_t toWrite = std::min(nSamples, freeSpace);
        for (size_t i = 0; i < toWrite; ++i) {
            float v = wetBuf[i];
            if (!std::isfinite(v)) v = 0.0f;
            pcmRing_[(w + i) % kOutRingCapacitySamples] = std::clamp(v, -4.0f, 4.0f);
        }
        pcmWritePos_.store(w + toWrite, std::memory_order_release);
    }
}

void RemoteBridgeNode::process(StereoBufferView& audio, const ProcessContext& ctx) noexcept {
    if (bypassed_ || ctx.numFrames <= 0) return;
    const int32_t n = std::min(ctx.numFrames, kMaxBlockFrames);

    if (!connected_.load(std::memory_order_acquire)) {
        if (kind_ == NodeKind::Instrument) {
            std::memset(audio.left, 0, static_cast<size_t>(n) * sizeof(float));
            std::memset(audio.right, 0, static_cast<size_t>(n) * sizeof(float));
        }
        return;
    }

    // Handle reset() flush smoothly on the audio thread (zero hard clicks!)
    if (pendingResetFlush_.exchange(false, std::memory_order_acq_rel)) {
        pcmReadPos_.store(pcmWritePos_.load(std::memory_order_acquire), std::memory_order_release);
        if (primed_ && (std::fabs(lastSampleL_) > 1e-5f || std::fabs(lastSampleR_) > 1e-5f)) {
            fadeOutStartL_ = lastSampleL_;
            fadeOutStartR_ = lastSampleR_;
            fadeOutRemaining_ = kFadeFrames;
        }
        primed_ = false;
        fadeInRemaining_ = 0;
    }

    // Populate audio-thread-owned staging block (zero stack/heap allocation!)
    OutgoingBlock& blk = rtStagingBlock_;
    blk.numFrames = static_cast<uint32_t>(n);
    blk.sampleRate = static_cast<float>(ctx.sampleRate);
    blk.hasDryAudio = (kind_ == NodeKind::AudioEffect) ? 1u : 0u;
    blk.transportPlaying = ctx.transportPlaying ? 1u : 0u;

    uint16_t mc = 0;
    if (ctx.midiIn) {
        const int32_t total = ctx.midiIn->count;
        for (int32_t i = 0; i < total; ++i) {
            const MidiEvent& me = ctx.midiIn->events[i];
            bridge::WireMidiEvent we{};
            we.sampleOffset = static_cast<uint32_t>(std::clamp(me.sampleOffset, 0, n - 1));
            bool valid = false;
            if (me.kind == UmpMessageKind::NoteOn) {
                we.status = static_cast<uint8_t>(0x90u | (me.channel & 0x0Fu));
                we.data1 = static_cast<uint8_t>(me.noteOrCc & 0x7Fu);
                we.data2 = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                valid = true;
            } else if (me.kind == UmpMessageKind::NoteOff) {
                we.status = static_cast<uint8_t>(0x80u | (me.channel & 0x0Fu));
                we.data1 = static_cast<uint8_t>(me.noteOrCc & 0x7Fu);
                we.data2 = 0;
                valid = true;
            } else if (me.kind == UmpMessageKind::ControlChange) {
                we.status = static_cast<uint8_t>(0xB0u | (me.channel & 0x0Fu));
                we.data1 = static_cast<uint8_t>(me.noteOrCc & 0x7Fu);
                we.data2 = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                valid = true;
            } else if (me.kind == UmpMessageKind::PitchBend) {
                const int pb = std::clamp(static_cast<int>((me.value + 1.0f) * 8192.0f), 0, 16383);
                we.status = static_cast<uint8_t>(0xE0u | (me.channel & 0x0Fu));
                we.data1 = static_cast<uint8_t>(pb & 0x7F);
                we.data2 = static_cast<uint8_t>((pb >> 7) & 0x7F);
                valid = true;
            } else if (me.kind == UmpMessageKind::PolyAftertouch) {
                we.status = static_cast<uint8_t>(0xA0u | (me.channel & 0x0Fu));
                we.data1 = static_cast<uint8_t>(me.noteOrCc & 0x7F);
                we.data2 = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                valid = true;
            } else if (me.kind == UmpMessageKind::ChannelPressure) {
                we.status = static_cast<uint8_t>(0xD0u | (me.channel & 0x0Fu));
                we.data1 = static_cast<uint8_t>(std::clamp(me.value, 0.0f, 1.0f) * 127.0f);
                we.data2 = 0;
                valid = true;
            }
            if (!valid) continue;

            if (mc < kMaxBlockMidi) {
                blk.midi[mc++] = we;
            } else if (!offlineSync_) {
                // Overflow events go straight into dedicated lossless MIDI ring
                we.sampleOffset = 0;
                pendingMidi_.push(we);
            }
        }
    }
    blk.midiCount = mc;

    if (blk.hasDryAudio) {
        for (int32_t i = 0; i < n; ++i) {
            blk.dryInterleaved[static_cast<size_t>(i) * 2] = audio.left[i];
            blk.dryInterleaved[static_cast<size_t>(i) * 2 + 1] = audio.right[i];
        }
    }

    // Offline Export Mode: synchronous exact-block roundtrip
    if (offlineSync_) {
        if (processBlockSync(blk, syncOutInterleaved_) &&
            syncOutInterleaved_.size() >= static_cast<size_t>(n) * 2) {
            for (int32_t i = 0; i < n; ++i) {
                float l = syncOutInterleaved_[static_cast<size_t>(i) * 2];
                float r = syncOutInterleaved_[static_cast<size_t>(i) * 2 + 1];
                if (!std::isfinite(l)) l = 0.0f;
                if (!std::isfinite(r)) r = 0.0f;
                audio.left[i] = std::clamp(l, -4.0f, 4.0f);
                audio.right[i] = std::clamp(r, -4.0f, 4.0f);
            }
        } else if (kind_ == NodeKind::Instrument) {
            std::memset(audio.left, 0, static_cast<size_t>(n) * sizeof(float));
            std::memset(audio.right, 0, static_cast<size_t>(n) * sizeof(float));
        }
        return;
    }

    // Live Streaming Mode: push to lock-free queue; if full, rescue ALL MIDI events into lossless pendingMidi_!
    if (!outgoingBlocks_.push(blk)) {
        for (uint16_t i = 0; i < mc; ++i) {
            bridge::WireMidiEvent rescue = blk.midi[i];
            rescue.sampleOffset = 0;
            pendingMidi_.push(rescue);
        }
    }
    wakeCv_.notify_one();

    // Adaptive jitter buffer pre-roll: max(batchFrames * 2, ceil(rttSec * sampleRate * 2.2)), clamped [1024, 16384]
    const int32_t batchFrames = std::clamp(currentBatchFrames_.load(std::memory_order_relaxed), 512, kMaxBlockFrames);
    const int32_t rttUs = std::max<int32_t>(0, lastRttUs_.load(std::memory_order_relaxed));
    const double rttSec = static_cast<double>(rttUs) * 1e-6;
    const int32_t rttPreRoll = static_cast<int32_t>(std::ceil(rttSec * sampleRate_ * 2.2));
    const int32_t preRollFrames = std::clamp(std::max(batchFrames * 2, rttPreRoll), 1024, 16384);
    const size_t preRollSamples = static_cast<size_t>(preRollFrames) * 2;
    latencySamples_.store(preRollFrames, std::memory_order_relaxed);

    const size_t neededSamples = static_cast<size_t>(n) * 2;
    size_t r = pcmReadPos_.load(std::memory_order_relaxed);
    const size_t w = pcmWritePos_.load(std::memory_order_acquire);
    const size_t avail = w - r;

    auto renderLinearFadeOut = [&](int32_t startIdx) {
        for (int32_t i = startIdx; i < n; ++i) {
            if (fadeOutRemaining_ > 0) {
                const float gain = static_cast<float>(fadeOutRemaining_ - 1) / static_cast<float>(kFadeFrames);
                const float l = fadeOutStartL_ * gain;
                const float rr = fadeOutStartR_ * gain;
                audio.left[i] = l;
                audio.right[i] = rr;
                lastSampleL_ = l;
                lastSampleR_ = rr;
                --fadeOutRemaining_;
            } else {
                audio.left[i] = 0.0f;
                audio.right[i] = 0.0f;
                lastSampleL_ = 0.0f;
                lastSampleR_ = 0.0f;
            }
        }
    };

    if (!primed_) {
        if (avail >= preRollSamples && avail >= neededSamples) {
            primed_ = true;
            fadeInRemaining_ = kFadeFrames;
            fadeOutRemaining_ = 0;
        } else {
            if (fadeOutRemaining_ > 0) {
                renderLinearFadeOut(0);
            } else if (kind_ == NodeKind::Instrument) {
                std::memset(audio.left, 0, static_cast<size_t>(n) * sizeof(float));
                std::memset(audio.right, 0, static_cast<size_t>(n) * sizeof(float));
                lastSampleL_ = 0.0f;
                lastSampleR_ = 0.0f;
            }
            return;
        }
    }

    if (w - r >= neededSamples) {
        // Never jump read pointer mid-waveform: only trim extreme backlog (> 3x pre-roll) via 128-frame crossfade
        const size_t highWaterSamples = std::min<size_t>(
            kOutRingCapacitySamples - 8192,
            std::max<size_t>(preRollSamples * 3, static_cast<size_t>(32768))
        );
        if (avail > highWaterSamples && w >= preRollSamples + neededSamples) {
            const size_t newR = (w - preRollSamples) & ~size_t(1);
            const int32_t cfFrames = std::min<int32_t>(n, kFadeFrames);
            for (int32_t i = 0; i < n; ++i) {
                const size_t newIdx = (newR + static_cast<size_t>(i) * 2) % kOutRingCapacitySamples;
                float l = pcmRing_[newIdx];
                float rr = pcmRing_[newIdx + 1];
                if (i < cfFrames) {
                    const size_t oldIdx = (r + static_cast<size_t>(i) * 2) % kOutRingCapacitySamples;
                    const float alpha = static_cast<float>(i + 1) / static_cast<float>(cfFrames);
                    l = pcmRing_[oldIdx] * (1.0f - alpha) + l * alpha;
                    rr = pcmRing_[oldIdx + 1] * (1.0f - alpha) + rr * alpha;
                }
                if (fadeInRemaining_ > 0) {
                    const float gain = static_cast<float>(kFadeFrames - fadeInRemaining_ + 1) / static_cast<float>(kFadeFrames);
                    l *= gain;
                    rr *= gain;
                    --fadeInRemaining_;
                }
                audio.left[i] = l;
                audio.right[i] = rr;
                lastSampleL_ = l;
                lastSampleR_ = rr;
            }
            pcmReadPos_.store(newR + neededSamples, std::memory_order_release);
        } else {
            for (int32_t i = 0; i < n; ++i) {
                const size_t idx = (r + static_cast<size_t>(i) * 2) % kOutRingCapacitySamples;
                float l = pcmRing_[idx];
                float rr = pcmRing_[idx + 1];
                if (fadeInRemaining_ > 0) {
                    const float gain = static_cast<float>(kFadeFrames - fadeInRemaining_ + 1) / static_cast<float>(kFadeFrames);
                    l *= gain;
                    rr *= gain;
                    --fadeInRemaining_;
                }
                audio.left[i] = l;
                audio.right[i] = rr;
                lastSampleL_ = l;
                lastSampleR_ = rr;
            }
            pcmReadPos_.store(r + neededSamples, std::memory_order_release);
        }
    } else {
        // Underrun: consume any remaining partial frames, then smooth 128-sample linear fade-out
        const int32_t partialFrames = std::min<int32_t>(n, static_cast<int32_t>((w - r) / 2));
        for (int32_t i = 0; i < partialFrames; ++i) {
            const size_t idx = (r + static_cast<size_t>(i) * 2) % kOutRingCapacitySamples;
            float l = pcmRing_[idx];
            float rr = pcmRing_[idx + 1];
            if (fadeInRemaining_ > 0) {
                const float gain = static_cast<float>(kFadeFrames - fadeInRemaining_ + 1) / static_cast<float>(kFadeFrames);
                l *= gain;
                rr *= gain;
                --fadeInRemaining_;
            }
            audio.left[i] = l;
            audio.right[i] = rr;
            lastSampleL_ = l;
            lastSampleR_ = rr;
        }
        if (partialFrames > 0) {
            pcmReadPos_.store(r + static_cast<size_t>(partialFrames) * 2, std::memory_order_release);
        }
        fadeOutStartL_ = lastSampleL_;
        fadeOutStartR_ = lastSampleR_;
        fadeOutRemaining_ = kFadeFrames;
        renderLinearFadeOut(partialFrames);
        primed_ = false;
        fadeInRemaining_ = 0;
    }
}

} // namespace irideswave::android
