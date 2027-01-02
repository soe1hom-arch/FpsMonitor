package com.FpsMonitor;

final class TelemetryCommand {

    private TelemetryCommand() {}

    static String build(long monotonicNowNs) {
        return String.format(java.util.Locale.US, """
                NOW_NS=%d

                json_escape() {
                    printf '%%s' "$1" | tr -d '\\r\\n' | sed 's/\\\\/\\\\\\\\/g; s/"/\\\\"/g'
                }

                cpu_sample() {
                    awk '/^cpu / {
                        t=0
                        for(i=2;i<=9 && i<=NF;i++) t+=$i
                        print t, $5+$6
                        exit
                    }' /proc/stat 2>/dev/null
                }

                set -- $(cpu_sample)
                T1=${1:-0}
                I1=${2:-0}
                sleep 0.12

                set -- $(cpu_sample)
                T2=${1:-0}
                I2=${2:-0}

                DT=$((T2-T1))
                DI=$((I2-I1))
                CPU=null

                if [ "$DT" -gt 0 ] 2>/dev/null; then
                    CPU=$(((DT-DI)*100/DT))
                    [ "$CPU" -lt 0 ] && CPU=0
                    [ "$CPU" -gt 100 ] && CPU=100
                fi

                MT=$(awk '/^MemTotal:/ {
                    print int($2/1024)
                    exit
                }' /proc/meminfo 2>/dev/null)

                MA=$(awk '/^MemAvailable:/ {
                    print int($2/1024)
                    exit
                }' /proc/meminfo 2>/dev/null)

                MU=null
                [ -n "$MT" ] && [ -n "$MA" ] && MU=$((MT-MA))

                BAT=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null | tr -d '\\r')
                [ -z "$BAT" ] && BAT=N/A

                BTT=$(cat /sys/class/power_supply/battery/temp 2>/dev/null | tr -d '\\r')
                [ -z "$BTT" ] && BTT=N/A

                CPUF=N/A
                for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq; do
                    if [ -r "$f" ]; then
                        CPUF=$(cat "$f" 2>/dev/null)
                        break
                    fi
                done

                GPUF=N/A
                for f in /sys/class/devfreq/*/cur_freq /sys/class/kgsl/kgsl-3d0/gpuclk; do
                    if [ -r "$f" ]; then
                        GPUF=$(cat "$f" 2>/dev/null)
                        break
                    fi
                done

                GPUU=N/A
                for f in /sys/class/devfreq/*/gpu_busy_percentage /sys/class/devfreq/*/utilization /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage; do
                    if [ -r "$f" ]; then
                        GPUU=$(cat "$f" 2>/dev/null)
                        break
                    fi
                done

                detect_pkg() {
                    L=$(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*[ ]u[0-9]+ ([A-Za-z0-9_.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    L=$(dumpsys activity top 2>/dev/null | grep -m1 'ACTIVITY ')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*ACTIVITY ([A-Za-z0-9_.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    L=$(dumpsys window windows 2>/dev/null | grep -m1 'mCurrentFocus')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*[ ]([A-Za-z0-9_.]+)\\/[A-Za-z0-9_.$]+.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    L=$(dumpsys window windows 2>/dev/null | grep -m1 'mFocusedApp')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*[ ]u[0-9]+ ([A-Za-z0-9_.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    return 1
                }

                PKG=$(detect_pkg)

                FPS='"value":null,"frame_time_ms":null,"note":"No recent frame presentation timestamps"'
                FPS_SOURCE=unavailable

                if [ -n "$PKG" ]; then

                    dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1
                    TS_DUMP=$(dumpsys SurfaceFlinger --timestats -dump 2>/dev/null)

                    TS_MET=$(printf '%%s\\n' "$TS_DUMP" | awk -v pkg="$PKG" '

                        function flush_layer() {
                            if (layer != "" &&
                                (pname == pkg || index(layer, pkg) > 0) &&
                                avg + 0 > 0 &&
                                frames + 0 > 1) {

                                if (frames + 0 > best_frames) {
                                    best_fps = avg + 0
                                    best_frames = frames + 0
                                }
                            }
                        }

                        /^layerName = / {
                            flush_layer()
                            layer=$0
                            sub(/^layerName = /, "", layer)
                            pname=""
                            frames=0
                            avg=0
                            next
                        }

                        /^packageName = / {
                            pname=$0
                            sub(/^packageName = /, "", pname)
                            next
                        }

                        /^totalFrames = / {
                            frames=$0
                            sub(/^totalFrames = /, "", frames)
                            next
                        }

                        /^averageFPS = / {
                            avg=$0
                            sub(/^averageFPS = /, "", avg)
                            next
                        }

                        END {
                            flush_layer()
                            if (best_fps > 0)
                                printf "%%.2f %%d\\n", best_fps, best_frames
                        }
                    ')

                    set -- $TS_MET
                    TFPS=${1:-}
                    TFRAMES=${2:-0}

                    if [ -n "$TFPS" ] && [ "$TFPS" != "0" ]; then
                        FPS=$(printf '"value":%s,"frame_time_ms":null,"note":"SurfaceFlinger TimeStats average (%s frames)"' "$TFPS" "$TFRAMES")
                        FPS_SOURCE=SurfaceFlinger-TimeStats
                    fi

                    if [ "$FPS_SOURCE" = unavailable ]; then

                        ALL_LAYERS=$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F "$PKG")
                        PREFERRED=$(printf '%%s\\n' "$ALL_LAYERS" | grep -Ei 'SurfaceView|BLAST')
                        OTHER=$(printf '%%s\\n' "$ALL_LAYERS" | grep -Eiv 'SurfaceView|BLAST')
                        CANDIDATES=$( {
                            printf '%%s\\n' "$PREFERRED"
                            printf '%%s\\n' "$OTHER"
                        } | awk 'NF && !seen[$0]++' | head -n 16 )

                        BEST=''
                        BESTN=0
                        ANCHOR_NS="$NOW_NS"

                        while IFS= read -r LAYER; do
                            [ -z "$LAYER" ] && continue
                            RAW=$(dumpsys SurfaceFlinger --latency "$LAYER" 2>/dev/null)

                            MET=$(printf '%%s\\n' "$RAW" | awk -v now="$ANCHOR_NS" '
                                NR==1 { next }
                                NF>=3 {
                                    t=$2+0
                                    if (t>0 && t<=now+3000000000 && t>=now-5000000000) {
                                        a[++n]=t
                                    }
                                }
                                END {
                                    if (n<2) exit
                                    first=a[1]; last=a[n]; span=last-first
                                    if (span<=0) exit
                                    fps=(n-1)*1000000000/span
                                    ms=span/(n-1)/1000000
                                    printf "%%.1f %%.2f %%d\\n", fps, ms, n
                                }
                            ')

                            set -- $MET
                            FV=${1:-}
                            FM=${2:-}
                            FN=${3:-0}

                            if [ -n "$FV" ] && [ "$FN" -gt "$BESTN" ] 2>/dev/null; then
                                BEST="$FV $FM"
                                BESTN=$FN
                            fi
                        done <<EOF
$CANDIDATES
EOF

                        if [ -n "$BEST" ]; then
                            set -- $BEST
                            FPS=$(printf '"value":%s,"frame_time_ms":%s,"note":"SurfaceFlinger actual-present timestamps"' "$1" "$2")
                            FPS_SOURCE=SurfaceFlinger-latency
                        fi
                    fi

                    if [ "$FPS_SOURCE" = unavailable ]; then

                        GFX=$(dumpsys gfxinfo "$PKG" framestats 2>/dev/null)

                        GMET=$(printf '%%s\\n' "$GFX" | awk -F, -v now="$NOW_NS" '
                            /Flags,IntendedVsync/ {
                                for(i=1;i<=NF;i++) {
                                    gsub(/^[ \\t]+|[ \\t]+$/, "", $i)
                                    if($i=="FrameCompleted") col=i
                                }
                                next
                            }
                            col>0 && $col ~ /^[0-9]+$/ && $col>0 &&
                            $col<=now+2000000000 && $col>=now-5000000000 {
                                a[++n]=$col
                            }
                            END {
                                if(n<2) exit
                                first=a[1]; last=a[n]; span=last-first
                                if(span<=0) exit
                                fps=(n-1)*1000000000/span
                                ms=span/(n-1)/1000000
                                printf "%%.1f %%.2f\\n", fps, ms
                            }
                        ')

                        set -- $GMET
                        GF=${1:-}
                        GMS=${2:-}

                        if [ -n "$GF" ] && [ -n "$GMS" ]; then
                            FPS=$(printf '"value":%s,"frame_time_ms":%s,"note":"GfxInfo View/HWUI frames"' "$GF" "$GMS")
                            FPS_SOURCE=GfxInfo
                        fi
                    fi
                fi

                PKGJ=null
                [ -n "$PKG" ] && PKGJ="\\"$(json_escape "$PKG")\\""

                THERM=''
                FIRST=1
                COUNT=0

                for Z in /sys/class/thermal/thermal_zone*; do
                    [ "$COUNT" -ge 16 ] && break
                    [ -r "$Z/temp" ] || continue

                    TY=$(cat "$Z/type" 2>/dev/null)
                    TV=$(cat "$Z/temp" 2>/dev/null)
                    [ -z "$TV" ] && continue

                    [ "$FIRST" -eq 0 ] && THERM="$THERM,"
                    FIRST=0
                    COUNT=$((COUNT+1))

                    THERM="$THERM{\\"name\\":\\"$(json_escape "${TY:-unknown}")\\",\\"raw\\":\\"$(json_escape "$TV")\\"}"
                done

                printf '{"timestamp":"%%s","cpu":{"usage_percent":%%s,"frequency_khz":"%%s"},"gpu":{"utilization":"%%s","frequency":"%%s"},"memory":{"total_mb":%%s,"used_mb":%%s},"battery":{"level":"%%s","temperature_raw":"%%s"},"display":{"refresh_rate_hz":"N/A"},"fps":{%%s,"package":%%s,"source":"%%s"},"thermal":[%%s]}\\n' \\
                  "$(date +%%s)" "$CPU" "$CPUF" "$GPUU" "$GPUF" "${MT:-null}" "$MU" "$BAT" "$BTT" "$FPS" "$PKGJ" "$FPS_SOURCE" "$THERM"

                """, Math.max(0L, monotonicNowNs));
    }
}