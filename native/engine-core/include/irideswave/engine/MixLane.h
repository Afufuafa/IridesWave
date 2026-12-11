#pragma once
#include <algorithm>
#include <cmath>
#include <vector>
namespace irideswave {
struct MixPoint { double beat; float value; };
struct MixLane {
    std::vector<MixPoint> points;
    bool valid(float lo,float hi) const noexcept {
        double prev=-1; for(auto& p:points){if(!std::isfinite(p.beat)||p.beat<0||p.beat<=prev||!(p.value>=lo&&p.value<=hi))return false;prev=p.beat;}return true;
    }
    float read(double beat,float manual) const noexcept {
        if(points.empty()||!std::isfinite(beat)||beat<points.front().beat)return manual;
        auto it=std::upper_bound(points.begin(),points.end(),beat,[](double t,const MixPoint& p){return t<p.beat;});
        auto& a=*(it-1);if(it==points.end())return a.value;
        return static_cast<float>(a.value+(it->value-a.value)*((beat-a.beat)/(it->beat-a.beat)));
    }
};
}
