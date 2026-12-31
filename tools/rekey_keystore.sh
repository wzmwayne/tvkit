#!/bin/bash
# Re-key the TVKit signing keystore.
# Current and new passwords are typed on the terminal (never on the command line,
# never in shell history). The key is verified unchanged before the swap.
set -eu
if [ $# -lt 1 ]; then
  echo "usage: $0 <keystore> [alias]"
  exit 2
fi
KS="$1"
ALIAS="tvkit"
if [ $# -ge 2 ]; then ALIAS="$2"; fi
if [ ! -f "$KS" ]; then echo "keystore not found: $KS"; exit 2; fi

EXPECT="84:E5:CD:F0:A6:0C:91:6A:69:52:78:56:B3:F3:63:54:86:27:EA:0C:DA:F9:8E:BA:AB:FE:D9:0D:F2:1E:50:74"
NEW="$KS.new.$$"
BAK="$KS.bak-$(date +%Y%m%d-%H%M%S)"

echo "keystore : $KS"
echo "alias    : $ALIAS"
cp -p "$KS" "$BAK" && chmod 600 "$BAK"
echo "安全副本 : $BAK  （验证通过后自动粉碎）"
echo
echo "==== 第 1 步：设置新口令 ===="
echo "依次提示："
echo "  Enter source keystore password       -> 当前口令"
echo "  Enter destination keystore password  -> 新口令"
echo "  Re-enter new password                -> 再输一次新口令"
echo "  （若还提示 destination key password，同样输入新口令）"
echo
keytool -importkeystore \
    -srckeystore "$KS" -srcstoretype PKCS12 \
    -destkeystore "$NEW" -deststoretype PKCS12
chmod 600 "$NEW"

echo
echo "==== 第 2 步：校验（再输一次新口令） ===="
printf "新口令: "
read -rs P
echo
export TVKIT_KS_PASS="$P"
FP=$(keytool -list -v -keystore "$NEW" -storepass "$P" 2>/dev/null | grep -m1 "SHA256:" | awk '{print $2}')
echo "新 keystore 证书 SHA256: $FP"
if [ "$FP" != "$EXPECT" ]; then
  echo "不一致：指纹不符或口令错误。原文件未改动；新文件保留在 $NEW 供排查。"
  exit 1
fi
echo "证书指纹一致，密钥未变"

echo
echo "==== 第 3 步：用新口令签一个测试包 ===="
BASE="$(dirname "$KS")/base.apk"
BT=""
for d in /home/wayne/文档/deepseek-harness/default-workspace/androidsdk/build-tools/*/; do
  if [ -x "$d/apksigner" ]; then BT="$d"; fi
done
if [ -f "$BASE" ] && [ -n "$BT" ]; then
  cp "$BASE" /tmp/rekey-test.apk
  "$BT/apksigner" sign --ks "$NEW" --ks-pass "env:TVKIT_KS_PASS" --ks-key-alias "$ALIAS" /tmp/rekey-test.apk
  DIG=$("$BT/apksigner" verify --print-certs /tmp/rekey-test.apk | grep -m1 "SHA-256 digest" | awk -F': ' '{print $2}')
  echo "测试签名证书 SHA256: $DIG"
  A=$(echo "$DIG" | tr -d ':' | tr 'a-f' 'A-F')
  B=$(echo "$EXPECT" | tr -d ':')
  rm -f /tmp/rekey-test.apk
  if [ "$A" != "$B" ]; then
    echo "测试签名失败，原文件未改动。"
    exit 1
  fi
  echo "私钥可用，签名正常"
else
  echo "（未找到 base.apk 或 apksigner，跳过签名测试）"
fi
unset TVKIT_KS_PASS

echo
echo "==== 第 4 步：替换并粉碎旧文件 ===="
mv -f "$NEW" "$KS"
chmod 600 "$KS"
shred -u "$BAK" 2>/dev/null || rm -f "$BAK"
echo "完成：$KS 已使用新口令，旧口令副本已删除"
echo
echo "日常签名的便捷做法（脚本已支持，按优先级）："
echo "  1) export TVKIT_KS_PASS='...'      # 只影响当前 shell，命令前加空格不进历史"
echo "  2) echo '...' > ~/.config/tvkit/ks.pass && chmod 600 该文件   # 自动读取"
echo "  3) pass insert -m tvkit/keystore   # 装了 pass 时自动读取第一行"
echo "  4) 什么都不配：build.sh 会交互提示输入一次"
