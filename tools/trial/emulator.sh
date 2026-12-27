#!/usr/bin/env bash
# The build tools and a simulated Android (phone), in folders of their own; deleted at the end.
S=/tmp/claude-1000/s/620898779151/scratchpad; E=$HOME/.cache/enlace-emulator; cd ~/projects/enlace; t0=$(date +%s)
eval "$(tools/toolchain.sh $S/tc)" || exit 1; echo "tools ready after $(( $(date +%s)-t0 )) s"
mkdir -p $E/sdk $E/avd/phone.avd; cp -r $ANDROID_HOME/licenses $E/sdk/
printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-34\n' "$E/avd/phone.avd" > $E/avd/phone.ini
cat > $E/avd/phone.avd/config.ini <<'C'
AvdId=phone
avd.ini.displayname=phone
abi.type=x86_64
hw.cpu.arch=x86_64
hw.cpu.ncore=4
image.sysdir.1=system-images/android-34/google_apis/x86_64/
tag.id=google_apis
hw.lcd.width=1080
hw.lcd.height=2400
hw.lcd.density=420
hw.ramSize=2048
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
disk.dataPartition.size=3G
showDeviceFrame=no
C
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$E/sdk" "emulator" "platform-tools" "system-images;android-34;google_apis;x86_64" > $E/install.log 2>&1; echo "emulator downloaded after $(( $(date +%s)-t0 )) s"
A=$E/sdk/platform-tools/adb
ANDROID_SDK_ROOT=$E/sdk ANDROID_HOME=$E/sdk ANDROID_AVD_HOME=$E/avd nohup $E/sdk/emulator/emulator -avd phone -no-window -no-audio -no-boot-anim -no-snapshot > $E/emulator.log 2>&1 &
echo $! > $E/pid; for _ in $(seq 60); do [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
$A shell cmd uimode night yes > /dev/null; $A root > /dev/null; sleep 2; $A wait-for-device
# Only the stand-in service: nothing of his, and nothing outside.
$A shell ip6tables -I OUTPUT 1 ! -o lo -j REJECT; $A shell iptables -I OUTPUT 1 ! -o lo -j REJECT; $A shell iptables -I OUTPUT 1 -d 10.0.2.2 -p tcp --dport 47812 -j ACCEPT
echo "booted=$($A shell getprop sys.boot_completed | tr -d '\r') after $(( $(date +%s)-t0 )) s"
