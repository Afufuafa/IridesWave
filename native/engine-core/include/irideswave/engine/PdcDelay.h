#pragma once
#include <algorithm>
#include <vector>
#include "irideswave/core/Types.h"

namespace irideswave {
// Per-edge stereo delay; storage is reserved on the control thread. add() accepts
// arbitrary block sizes (including transport-split blocks), never allocates in render.
// Gains ramp linearly from the previous block's target to the new one, so block-rate
// automation changes do not produce steps at block boundaries.
class PdcDelay {
    std::vector<float> left_,right_;
    size_t cursor_{0}, discard_{0};
    bool snap_{true};
    float lastL_{0}, lastR_{0};
public:
    bool allocate(int frames, size_t& budget) {
        if(frames<0 || static_cast<size_t>(frames)>budget) return false;
        budget-=frames; left_.assign(frames,0.f); right_.assign(frames,0.f);cursor_=0;snap_=true;discard_=0;return true;
    }
    bool empty() const noexcept {return left_.empty();}
    void clear() noexcept {discard_=left_.size();cursor_=0;snap_=true;} // lazy invalidation, O(1) on seek
    void add(StereoBufferView dst,StereoBufferView src,float gainL,float gainR) noexcept {
        const int n=dst.numFrames; if(n<=0) return;
        const float fromL=snap_?gainL:lastL_, fromR=snap_?gainR:lastR_;
        const float stepL=(gainL-fromL)/static_cast<float>(n), stepR=(gainR-fromR)/static_cast<float>(n);
        const bool delayed=!left_.empty();
        float gl=fromL, gr=fromR;
        for(int i=0;i<n;++i){
            gl+=stepL; gr+=stepR;
            const float inL=i<src.numFrames?src.left[i]:0.f, inR=i<src.numFrames?src.right[i]:0.f;
            if(!delayed){ dst.left[i]+=inL*gl; dst.right[i]+=inR*gr; continue; }
            if(discard_) --discard_; else {dst.left[i]+=left_[cursor_];dst.right[i]+=right_[cursor_];}
            left_[cursor_]=inL*gl; right_[cursor_]=inR*gr;
            if(++cursor_==left_.size())cursor_=0;
        }
        lastL_=gainL; lastR_=gainR; snap_=false;
    }
};
}
