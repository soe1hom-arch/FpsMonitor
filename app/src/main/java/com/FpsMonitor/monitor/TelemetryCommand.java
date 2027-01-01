package com.FpsMonitor;

final class TelemetryCommand {

    private TelemetryCommand() {}

    static String build(long monotonicNowNs) {
        return String.format(java.util.Locale.US, """
                NOW_NS=%d

                json_escape() {
                    printf '%%s' "$1"	sed 's/\\\\/\\\\\\\\/g; s/"/\\\\"/g'
                }

                cpu_sample() {
                    awk '/^cpu / {
                        t=0
                        for(i=2;i<=NF;i++) t+=$i
                        print t, $5+$6
                        exit
                    }' /proc/stat 2>/dev/null
                }

                set -- $(cpu_sample)
                T1=${1:-0}
                I1=${2:-0}
                sleep 0.15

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

                BAT=$(cat /sys/class/power_supply/battery/capacity 2>/dev/null	tr -d '\\r')
                [ -n "$BAT" ]		BAT=N/A

                BTT=$(cat /sys/class/power_supply/battery/temp 2>/dev/null	tr -d '\\r')
                [ -n "$BTT" ]		BTT=N/A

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

                FG=$(dumpsys activity activities 2>/dev/null
                    grep -m1 -E 'topResumedActivity	mResumedActivity')

                PKG=$(printf '%%s\\\\n' "$FG"
                    sed -nE 's/.*u[0-9]+ ([A-Za-z0-9_.]+)\\\\/.*/\\\\1/p'
                    head -n1)

                if [ -z "$PKG" ]; then
                    FG=$(dumpsys window windows 2>/dev/null
                        grep -m1 mCurrentFocus)

                    PKG=$(printf '%%s\\\\n' "$FG"
                        sed -nE 's/.*u[0-9]+ ([A-Za-z0-9_.]+)\\\\/.*/\\\\1/p'
                        head -n1)
                fi

                FPS='"value":null,"frame_time_ms":null,"note":"No recent frame presentation timestamps"'
                FPS_SOURCE=unavailable

                if [ -n "$PKG" ]; then

                    # SurfaceFlinger TimeStats
                    dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1

                    TS_DUMP=$(dumpsys SurfaceFlinger --timestats -dump 2>/dev/null)

                    TS_MET=$(printf '%%s\\\\n' "$TS_DUMP"
                        awk -v pkg="$PKG" '

                        function flush_layer() {
                            if (layer != "" &&
                                (pname == pkg		index(layer, pkg) > 0) &&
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
                                printf "%%.2f %%d\\\\n", best_fps, best_frames
                        }
                    ')

                    set -- $TS_MET
                    TFPS=${1:-}
                    TFRAMES=${2:-0}

                    if [ -n "$TFPS" ] && [ "$TFPS" != "0" ]; then
                        FPS=$(printf '\\"value\\":%%s,\\"frame_time_ms\\":null,\\"note\\":\\"SurfaceFlinger TimeStats average (%%s frames)\\"' "$TFPS" "$TFRAMES")
                        FPS_SOURCE=SurfaceFlinger-TimeStats
                    fi

                    # SurfaceFlinger latency fallback
                    if [ "$FPS_SOURCE" = unavailable ]; then

                        ALL_LAYERS=$(dumpsys SurfaceFlinger --list 2>/dev/null
                            grep -F "$PKG")

                        PREFERRED=$(printf '%%s\\\\n' "$ALL_LAYERS"
                            grep -Ei 'SurfaceView	BLAST')

                        OTHER=$(printf '%%s\\\\n' "$ALL_LAYERS"
                            grep -Eiv 'SurfaceView	BLAST')

                        TMP="/data/local/tmp/fpsmonitor_layers_$$"

                        {
                            printf '%%s\\\\n' "$PREFERRED"
                            printf '%%s\\\\n' "$OTHER"
                        }
                            awk 'NF && !seen[$0]++'
                            head -n 24 > "$TMP"

                        BEST=''
                        BESTN=0

                        while IFS= read -r LAYER; do

                            [ -n "$LAYER" ]		continue

                            RAW=$(dumpsys SurfaceFlinger --latency "$LAYER" 2>/dev/null)

                            MET=$(printf '%%s\\\\n' "$RAW"
                                awk -v now="$NOW_NS" '

                                NR==1 {
                                    next
                                }

                                NF>=3 {
                                    t=$2+0

                                    if (t>0 &&
                                        t<=now+1500000000 &&
                                        t>=now-2500000000) {
                                        a[++n]=t
                                    }
                                }

                                END {
                                    if (n<2) exit

                                    first=a[1]
                                    last=a[n]
                                    span=last-first

                                    if (span<=0) exit

                                    fps=(n-1)*1000000000/span
                                    ms=span/(n-1)/1000000

                                    printf "%%.1f %%.2f %%d\\\\n", fps, ms, n
                                }
                            ')

                            set -- $MET
                            FV=${1:-}
                            FM=${2:-}
                            FN=${3:-0}

                            if [ -n "$FV" ] &&
                               [ "$FN" -gt "$BESTN" ] 2>/dev/null; then
                                BEST="$FV $FM"
                                BESTN=$FN
                            fi

                        done < "$TMP"

                        rm -f "$TMP"

                        if [ -n "$BEST" ]; then
                            set -- $BEST

                            FPS=$(printf '\\"value\\":%%s,\\"frame_time_ms\\":%%s,\\"note\\":\\"SurfaceFlinger actual-present timestamps\\"' "$1" "$2")

                            FPS_SOURCE=SurfaceFlinger-latency
                        fi
                    fi

                    # GfxInfo fallback
                    if [ "$FPS_SOURCE" = unavailable ]; then

                        GFX=$(dumpsys gfxinfo "$PKG" framestats 2>/dev/null)

                        GMET=$(printf '%%s\\\\n' "$GFX"
                            awk -F, -v now="$NOW_NS" '

                            Flags,IntendedVsync {
                                for(i=1;i<=NF;i++) {
                                    gsub(^[ \\\\t]+	[ \\\\t]+$, "", $i)

                                    if($i=="FrameCompleted")
                                        col=i
                                }
                                next
                            }

                            col>0 &&
                            $col ~ ^[0-9]+$ &&
                            $col>0 &&
                            $col<=now+200000000 &&
                            $col>=now-2500000000 {
                                a[++n]=$col
                            }

                            END {
                                if(n<2) exit

                                first=a[1]
                                last=a[n]
                                span=last-first

                                if(span<=0) exit

                                fps=(n-1)*1000000000/span
                                ms=span/(n-1)/1000000

                                printf "%%.1f %%.2f\\\\n", fps, ms
                            }
                        ')

                        set -- $GMET
                        GF=${1:-}
                        GMS=${2:-}

                        if [ -n "$GF" ] && [ -n "$GMS" ]; then
                            FPS=$(printf '\\"value\\":%%s,\\"frame_time_ms\\":%%s,\\"note\\":\\"GfxInfo View/HWUI frames\\"' "$GF" "$GMS")
                            FPS_SOURCE=GfxInfo
                        fi
                    fi
                fi

                PKGJ=null
                [ -n "$PKG" ] && PKGJ="\\\\\\"$(json_escape "$PKG")\\\\\\""

                THERM=''
                FIRST=1

                for Z in /sys/class/thermal/thermal_zone*; do
                    [ -r "$Z/temp" ]		continue

                    TY=$(cat "$Z/type" 2>/dev/null)
                    TV=$(cat "$Z/temp" 2>/dev/null)

                    [ -n "$TV" ]		continue

                    [ "$FIRST" -eq 1 ]		THERM="$THERM,"
                    FIRST=0

                    THERM="$THERM{\\\\\\"name\\\\\\":\\\\\\"$(json_escape "${TY:-unknown}")\\\\\\",\\\\\\"raw\\\\\\":\\\\\\"$(json_escape "$TV")\\\\\\"}"
                done

                printf '{"timestamp":"%%s","cpu":{"usage_percent":%%s,"frequency_khz":"%%s"},"gpu":{"utilization":"%%s","frequency":"%%s"},"memory":{"total_mb":%%s,"used_mb":%%s},"battery":{"level":"%%s","temperature_raw":"%%s"},"display":{"refresh_rate_hz":"N/A"},"fps":{%%s,"package":%%s,"source":"%%s"},"thermal":[%%s]}\\\\n' \\\\
                  "$(date +%%s)" "$CPU" "$CPUF" "$GPUU" "$GPUF" "${MT:-null}" "$MU" "$BAT" "$BTT" "$FPS" "$PKGJ" "$FPS_SOURCE" "$THERM"

                """, Math.max(0L, monotonicNowNs));
    }
}