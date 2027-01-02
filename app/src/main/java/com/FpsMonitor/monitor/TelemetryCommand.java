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

                # Per-core counters are captured on both sides of the same sample window.
                CORE_BEFORE=$(awk '/^cpu[0-9]+ / {
                    t=0; for(i=2;i<=9 && i<=NF;i++) t+=$i
                    print $1, t, $5+$6
                }' /proc/stat 2>/dev/null)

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

                CORE_USAGE_LINES=$(awk -v before="$CORE_BEFORE" '
                    BEGIN {
                        n=split(before, lines, "\\n")
                        for(i=1;i<=n;i++) {
                            if(lines[i]=="") continue
                            split(lines[i], a, /[ \\t]+/)
                            old_total[a[1]]=a[2]+0
                            old_idle[a[1]]=a[3]+0
                        }
                    }
                    $1 ~ /^cpu[0-9]+$/ && ($1 in old_total) {
                        total=0; for(i=2;i<=9 && i<=NF;i++) total+=$i
                        idle=$5+$6
                        dt=total-old_total[$1]
                        di=idle-old_idle[$1]
                        if(dt>0) {
                            usage=int(((dt-di)*100/dt)+0.5)
                            if(usage<0) usage=0
                            if(usage>100) usage=100
                            printf "%%s:%%d\\n", $1, usage
                        }
                    }
                ' /proc/stat 2>/dev/null)

                CORE_JSON=''
                CORE_FIRST=1
                for ITEM in $CORE_USAGE_LINES; do
                    CNAME=${ITEM%%:*}
                    CLOAD=${ITEM#*:}
                    CID=${CNAME#cpu}
                    CBASE="/sys/devices/system/cpu/$CNAME/cpufreq"
                    CF=$(cat "$CBASE/scaling_cur_freq" 2>/dev/null)
                    [ -z "$CF" ] && CF=$(cat "/sys/devices/system/cpu/cpufreq/policy$CID/scaling_cur_freq" 2>/dev/null)
                    [ -z "$CF" ] && CF=N/A
                    CM=$(cat "$CBASE/cpuinfo_max_freq" 2>/dev/null)
                    [ -z "$CM" ] && CM=$(cat "$CBASE/scaling_max_freq" 2>/dev/null)
                    [ -z "$CM" ] && CM=N/A
                    CG=$(cat "$CBASE/scaling_governor" 2>/dev/null)
                    [ -z "$CG" ] && CG=N/A
                    CON=$(cat "/sys/devices/system/cpu/$CNAME/online" 2>/dev/null)
                    [ -z "$CON" ] && CON=1
                    [ "$CORE_FIRST" -eq 0 ] && CORE_JSON="$CORE_JSON,"
                    CORE_FIRST=0
                    CORE_JSON="$CORE_JSON{\\"id\\":\\"$CNAME\\",\\"usage_percent\\":$CLOAD,\\"frequency_khz\\":\\"$(json_escape "$CF")\\",\\"max_frequency_khz\\":\\"$(json_escape "$CM")\\",\\"governor\\":\\"$(json_escape "$CG")\\",\\"online\\":\\"$(json_escape "$CON")\\"}"
                done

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
                for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq /sys/devices/system/cpu/cpufreq/policy*/scaling_cur_freq; do
                    if [ -r "$f" ]; then
                        CPUF=$(cat "$f" 2>/dev/null)
                        [ -n "$CPUF" ] && break
                    fi
                done

                GPUF=N/A
                GPUF_PATH=''
                for f in /sys/class/devfreq/*gpu*/cur_freq /sys/class/devfreq/*kgsl*/cur_freq /sys/class/devfreq/*mali*/cur_freq /sys/class/devfreq/*pvr*/cur_freq /sys/class/devfreq/*g3d*/cur_freq /sys/class/kgsl/kgsl-3d0/devfreq/cur_freq /sys/class/kgsl/kgsl-3d0/gpuclk /sys/kernel/gpu/gpu_clock; do
                    if [ -r "$f" ]; then
                        V=$(cat "$f" 2>/dev/null | tr -d '\\r')
                        case "$V" in ''|*[!0-9]*) continue ;; esac
                        GPUF="$V"; GPUF_PATH="$f"; break
                    fi
                done
                if [ "$GPUF" = N/A ]; then
                    for f in /proc/gpufreq/gpufreq_status /proc/gpufreqv2/gpufreq_status; do
                        if [ -r "$f" ]; then
                            V=$(awk 'tolower($0) ~ /(current|cur).*freq/ { for(i=1;i<=NF;i++) if($i ~ /^[0-9]+([.][0-9]+)?$/) v=$i } END { if(v!="") print v }' "$f" 2>/dev/null)
                            if [ -n "$V" ]; then GPUF="$V"; GPUF_PATH="$f"; break; fi
                        fi
                    done
                fi

                GPUMAX=N/A
                for f in /sys/class/devfreq/*gpu*/max_freq /sys/class/devfreq/*kgsl*/max_freq /sys/class/devfreq/*mali*/max_freq /sys/class/devfreq/*pvr*/max_freq /sys/class/kgsl/kgsl-3d0/devfreq/max_freq /sys/class/kgsl/kgsl-3d0/max_gpuclk /sys/kernel/gpu/gpu_max_clock; do
                    if [ -r "$f" ]; then
                        V=$(cat "$f" 2>/dev/null | tr -d '\\r')
                        case "$V" in ''|*[!0-9]*) continue ;; esac
                        GPUMAX="$V"; break
                    fi
                done

                GPUVENDOR=Unknown
                case "$GPUF_PATH" in
                    *kgsl*|*kgsl-3d0*) GPUVENDOR=Adreno ;;
                    *mali*) GPUVENDOR=Mali ;;
                    *pvr*) GPUVENDOR=PowerVR ;;
                    *gpufreq*) GPUVENDOR=MediaTek ;;
                esac
                [ -r /sys/class/kgsl/kgsl-3d0/gpuclk ] && GPUVENDOR=Adreno
                [ -r /proc/gpufreq/gpufreq_status ] && GPUVENDOR=MediaTek
                [ -r /proc/gpufreqv2/gpufreq_status ] && GPUVENDOR=MediaTek
                if [ "$GPUVENDOR" = Unknown ]; then
                    for f in /sys/class/devfreq/*/name; do
                        [ -r "$f" ] || continue
                        N=$(cat "$f" 2>/dev/null | tr '[:upper:]' '[:lower:]')
                        case "$N" in
                            *mali*) GPUVENDOR=Mali; break ;;
                            *adreno*|*kgsl*) GPUVENDOR=Adreno; break ;;
                            *pvr*|*powervr*) GPUVENDOR=PowerVR; break ;;
                            *mtk*|*g3d*) GPUVENDOR=MediaTek; break ;;
                        esac
                    done
                fi

                GPUU_RAW=''
                GPUU_SOURCE=''
                for f in /sys/class/devfreq/*/gpu_busy_percentage /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/module/ged/parameters/gpu_loading /sys/kernel/gpu/gpu_busy /sys/kernel/gpu/gpu_load /sys/class/kgsl/kgsl-3d0/gpubusy /sys/class/devfreq/*/utilization; do
                    if [ -r "$f" ]; then
                        V=$(cat "$f" 2>/dev/null | tr -d '\\r')
                        [ -n "$V" ] || continue
                        GPUU_RAW="$V"; GPUU_SOURCE="$f"; break
                    fi
                done
                GPUU=N/A
                if [ -n "$GPUU_RAW" ]; then
                    GPUU=$(printf '%%s\\n' "$GPUU_RAW" | awk '
                        {
                            a=$1; b=$2
                            gsub(/%%/, "", a); gsub(/%%/, "", b)
                            if(a ~ /^[0-9]+([.][0-9]+)?$/ && b ~ /^[0-9]+([.][0-9]+)?$/ && b>0 && a<=b) v=(a*100/b)
                            else if(a ~ /^[0-9]+([.][0-9]+)?$/) v=a
                            else exit
                            if(v<0) v=0; if(v>100) v=100
                            printf "%%.1f", v
                        }
                    ')
                    [ -z "$GPUU" ] && GPUU=N/A
                fi

                DISPLAYFPS=null
                DISPLAYFPS_SOURCE=''
                for f in /sys/class/drm/sde-crtc-0/measured_fps /sys/devices/virtual/graphics/fb0/measured_fps; do
                    if [ -r "$f" ]; then
                        V=$(cat "$f" 2>/dev/null | tr -d '\\r')
                        case "$V" in ''|*[!0-9.]*) continue ;; esac
                        if awk -v v="$V" 'BEGIN { exit !(v>0 && v<1000) }'; then
                            DISPLAYFPS="$V"; DISPLAYFPS_SOURCE="$f"; break
                        fi
                    fi
                done

                detect_pkg() {
                    L=$(dumpsys activity activities 2>/dev/null | grep -m1 -E 'topResumedActivity|mResumedActivity|ResumedActivity')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*u[0-9]+[[:space:]]+([A-Za-z0-9_$.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    L=$(dumpsys activity top 2>/dev/null | grep -m1 'ACTIVITY ')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*ACTIVITY[[:space:]]+([A-Za-z0-9_$.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    L=$(dumpsys window windows 2>/dev/null | grep -m1 'mCurrentFocus')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*u[0-9]+[[:space:]]+([A-Za-z0-9_$.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    L=$(dumpsys window windows 2>/dev/null | grep -m1 'mFocusedApp')
                    if [ -n "$L" ]; then
                        P=$(printf '%%s\\n' "$L" | sed -nE 's/.*u[0-9]+[[:space:]]+([A-Za-z0-9_$.]+)\\/.*/\\1/p' | head -n1)
                        if [ -n "$P" ]; then printf '%%s' "$P"; return 0; fi
                    fi

                    return 1
                }

                PKG=$(detect_pkg)

                FPS='"value":null,"frame_time_ms":null,"note":"No recent frame presentation timestamps"'
                FPS_SOURCE=unavailable

                if [ -n "$PKG" ]; then
                    TS_DUMP=$(dumpsys SurfaceFlinger --timestats -dump 2>/dev/null)

                    TS_MET=$(printf '%%s\\n' "$TS_DUMP" | awk -v pkg="$PKG" '
                        function flush_layer() {
                            if (layer != "" && (pname == pkg || index(layer, pkg) > 0) && avg + 0 > 0 && frames + 0 > 1) {
                                if (frames + 0 > best_frames) { best_fps = avg + 0; best_frames = frames + 0 }
                            }
                        }
                        /^layerName[[:space:]]*=/ {
                            flush_layer()
                            layer=$0
                            sub(/^[^=]*=[[:space:]]*/, "", layer)
                            pname=""; frames=0; avg=0
                            next
                        }
                        /^packageName[[:space:]]*=/ {
                            pname=$0
                            sub(/^[^=]*=[[:space:]]*/, "", pname)
                            next
                        }
                        /^totalFrames[[:space:]]*=/ {
                            frames=$0
                            sub(/^[^=]*=[[:space:]]*/, "", frames)
                            next
                        }
                        /^averageFPS[[:space:]]*=/ {
                            avg=$0
                            sub(/^[^=]*=[[:space:]]*/, "", avg)
                            next
                        }
                        END { flush_layer(); if (best_fps > 0) printf "%%.2f %%d\\n", best_fps, best_frames }
                    ')

                    set -- $TS_MET
                    TFPS=${1:-}
                    TFRAMES=${2:-0}
                    if [ -n "$TFPS" ] && [ "$TFPS" != "0" ]; then
                        FPS=$(printf '"value":%%s,"frame_time_ms":null,"note":"SurfaceFlinger TimeStats average (%%s frames)"' "$TFPS" "$TFRAMES")
                        FPS_SOURCE=SurfaceFlinger-TimeStats
                    fi

                    if [ "$FPS_SOURCE" = unavailable ]; then
                        ALL_LAYERS=$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F "$PKG")
                        PREFERRED=$(printf '%%s\\n' "$ALL_LAYERS" | grep -Ei 'SurfaceView|BLAST')
                        OTHER=$(printf '%%s\\n' "$ALL_LAYERS" | grep -Eiv 'SurfaceView|BLAST')
                        CANDIDATES=$( { printf '%%s\\n' "$PREFERRED"; printf '%%s\\n' "$OTHER"; } | awk 'NF && !seen[$0]++' | head -n 16 )
                        BEST=''
                        BESTN=0
                        ANCHOR_NS="$NOW_NS"
                        while IFS= read -r LAYER; do
                            [ -z "$LAYER" ] && continue
                            RAW=$(dumpsys SurfaceFlinger --latency "$LAYER" 2>/dev/null)
                            MET=$(printf '%%s\\n' "$RAW" | awk -v now="$ANCHOR_NS" '
                                NR==1 { next }
                                NF>=3 { t=$2+0; if (t>0 && t<=now+3000000000 && t>=now-5000000000) a[++n]=t }
                                END { if(n<2) exit; first=a[1]; last=a[n]; span=last-first; if(span<=0) exit; fps=(n-1)*1000000000/span; ms=span/(n-1)/1000000; printf "%%.1f %%.2f %%d\\n", fps, ms, n }
                            ')
                            set -- $MET
                            FV=${1:-}; FM=${2:-}; FN=${3:-0}
                            if [ -n "$FV" ] && [ "$FN" -gt "$BESTN" ] 2>/dev/null; then BEST="$FV $FM"; BESTN=$FN; fi
                        done <<EOF_LAYERS
                $CANDIDATES
                EOF_LAYERS
                        if [ -n "$BEST" ]; then
                            set -- $BEST
                            FPS=$(printf '"value":%%s,"frame_time_ms":%%s,"note":"SurfaceFlinger actual-present timestamps"' "$1" "$2")
                            FPS_SOURCE=SurfaceFlinger-latency
                        fi
                    fi

                    if [ "$FPS_SOURCE" = unavailable ]; then
                        GFX=$(dumpsys gfxinfo "$PKG" framestats 2>/dev/null)
                        GMET=$(printf '%%s\\n' "$GFX" | awk -F, -v now="$NOW_NS" '
                            /Flags,IntendedVsync/ { for(i=1;i<=NF;i++) { gsub(/^[ \\t]+|[ \\t]+$/, "", $i); if($i=="FrameCompleted") col=i } next }
                            col>0 && $col ~ /^[0-9]+$/ && $col>0 && $col<=now+2000000000 && $col>=now-5000000000 { a[++n]=$col }
                            END { if(n<2) exit; first=a[1]; last=a[n]; span=last-first; if(span<=0) exit; fps=(n-1)*1000000000/span; ms=span/(n-1)/1000000; printf "%%.1f %%.2f\\n", fps, ms }
                        ')
                        set -- $GMET
                        GF=${1:-}; GMS=${2:-}
                        if [ -n "$GF" ] && [ -n "$GMS" ]; then
                            FPS=$(printf '"value":%%s,"frame_time_ms":%%s,"note":"GfxInfo View/HWUI frames"' "$GF" "$GMS")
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
                    TC=$(awk -v v="$TV" 'BEGIN { if(v !~ /^-?[0-9]+([.][0-9]+)?$/) exit; if(v>1000 || v< -1000) v=v/1000; else if(v>150 || v< -50) v=v/10; if(v>=-40 && v<=150) printf "%%.1f", v }')
                    [ "$FIRST" -eq 0 ] && THERM="$THERM,"
                    FIRST=0
                    COUNT=$((COUNT+1))
                    [ -z "$TC" ] && TC=null || TC="\\"$TC\\""
                    THERM="$THERM{\\"name\\":\\"$(json_escape "${TY:-unknown}")\\",\\"raw\\":\\"$(json_escape "$TV")\\",\\"temp_c\\":$TC}"
                done

                printf '{"timestamp":"%%s","cpu":{"usage_percent":%%s,"frequency_khz":"%%s","cores":[%%s]},"gpu":{"utilization":"%%s","utilization_source":"%%s","frequency":"%%s","max_frequency":"%%s","vendor":"%%s"},"memory":{"total_mb":%%s,"used_mb":%%s},"battery":{"level":"%%s","temperature_raw":"%%s"},"display":{"refresh_rate_hz":"N/A","measured_fps":%%s,"measured_fps_source":"%%s"},"fps":{%%s,"package":%%s,"source":"%%s"},"thermal":[%%s]}\\n' \\
                  "$(date +%%s)" "$CPU" "$CPUF" "$CORE_JSON" "$GPUU" "$(json_escape "$GPUU_SOURCE")" "$GPUF" "$GPUMAX" "$GPUVENDOR" "${MT:-null}" "$MU" "$BAT" "$BTT" "$DISPLAYFPS" "$(json_escape "$DISPLAYFPS_SOURCE")" "$FPS" "$PKGJ" "$FPS_SOURCE" "$THERM"

                """, Math.max(0L, monotonicNowNs));
    }
}
