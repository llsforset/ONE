#!/usr/bin/env bash
# ONE server 冒烟测试
# 覆盖：认证/租户隔离/权限/账单提交(人物=账号)/管理员直接添加/审核分配/待审核可见性/聊天/待办隐私/用户管理/参数校验
set -u
BASE=${SERVER_URL:-http://127.0.0.1:8090}
SUF=$$
TMP=/tmp/one-smoke-$$
pass=0; fail=0

check() {
  if [ "$2" = "$3" ]; then pass=$((pass+1)); echo "PASS: $1"
  else fail=$((fail+1)); echo "FAIL: $1 —— 实际[$2] 期望[$3]"; fi
}
jget() { python3 -c "import json,sys,decimal; d=json.load(sys.stdin, parse_float=decimal.Decimal); print($1)" 2>/dev/null; }
jlen() { python3 -c "import json,sys; print(len(json.load(sys.stdin)['data']))" 2>/dev/null; }
api() {
  local m=$1 p=$2 t=$3 d=$4
  if [ -n "$t" ]; then
    curl -s -X "$m" -H "Authorization: Bearer $t" -H "Content-Type: application/json" -d "$d" "$BASE$p"
  else
    curl -s -X "$m" -H "Content-Type: application/json" -d "$d" "$BASE$p"
  fi
}
up() { curl -s -X POST -H "Authorization: Bearer $1" -F "file=@$2;type=$3" "$BASE/api/uploads"; }
PNG_B64="iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
echo "$PNG_B64" | base64 -d > "$TMP.png"

echo "=== 0. 健康检查 ==="
curl -sf "$BASE/actuator/health" >/dev/null && check "actuator health" 0 0 || check "actuator health" 1 0

echo "=== 1. 管理员登录 + 基本信息 ==="
RA=$(api POST /api/auth/register "" "{\"username\":\"boss$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"管家A\",\"mode\":\"CREATE\",\"tenantName\":\"测试租户A\"}")
TOKEN_A=$(echo "$RA" | jget "d['data']['accessToken']")
ADMIN_ID=$(echo "$RA" | jget "d['data']['member']['id']")
CHAT_A=$(echo "$RA" | jget "d['data']['member']['chatId']")
check "注册租户A管理员" "$(echo "$RA" | jget "d['code']")" 0
check "chatId 已生成(8位)" "${#CHAT_A}" 8
JOIN=$(echo "$RA" | jget "d['data']['member']['joinCode']")
CHS=$(api GET /api/channels "$TOKEN_A" "")
check "渠道种子=花呗+信用卡" "$(echo "$CHS" | python3 -c "import json,sys; names=[x['name'] for x in json.load(sys.stdin)['data']]; print('花呗' in names and '信用卡' in names)")" "True"
HUA=$(echo "$CHS" | python3 -c "import json,sys; print([x['id'] for x in json.load(sys.stdin)['data'] if x['name']=='花呗'][0])")
P=$(api POST /api/persons "$TOKEN_A" "{\"name\":\"张三\"}")
check "建共享人物张三" "$(echo "$P" | jget "d['code']")" 0
PID=$(echo "$P" | jget "d['data']['id']")

echo "=== 2. 成员加入 + 账单提交（渠道+金额+截图，人物自动=提交人账号） ==="
RS=$(api POST /api/auth/register "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"小张\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN\"}")
TOKEN_S=$(echo "$RS" | jget "d['data']['accessToken']")
STAFF_ID=$(echo "$RS" | jget "d['data']['member']['id']")
CHAT_S=$(echo "$RS" | jget "d['data']['member']['chatId']")
check "成员加入" "$(echo "$RS" | jget "d['code']")" 0
NB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"amount\":\"500.00\"}")
check "无截图提交=400" "$(echo "$NB" | jget "d['code']")" 40000
IMG=$(up "$TOKEN_S" "$TMP.png" image/png | jget "d['data']['path']")
SB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"500.00\",\"imagePath\":\"$IMG\"}")
check "成员只填金额+截图提交=0" "$(echo "$SB" | jget "d['code']")" 0
SBID=$(echo "$SB" | jget "d['data']['id']")
check "状态=PENDING" "$(echo "$SB" | jget "d['data']['status']")" "PENDING"
check "成员视角渠道=花呗(自选可见)" "$(echo "$SB" | jget "d['data']['channelName']")" "花呗"
check "人物=提交人账号名(自动绑定)" "$(echo "$SB" | jget "d['data']['personName']")" "小张"
check "PENDING无日期(不进日历)" "$(echo "$SB" | jget "d['data']['occurAt']")" "None"

echo "=== 3. 未指派：所有管理员都能看到待审核 ==="
CA=$(api POST /api/members "$TOKEN_A" "{\"username\":\"admin2$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"二号管理员\",\"role\":\"ADMIN\"}")
check "管理员直接建号(admin2)" "$(echo "$CA" | jget "d['code']")" 0
TOKEN_A2=$(api POST /api/auth/login "" "{\"username\":\"admin2$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['data']['accessToken']")
check "admin2 可登录" "$(echo "$TOKEN_A2" | wc -c | tr -d ' ' | awk '{print ($1>50)?1:0}')" 1
check "未指派时A可见待审核" "$(api GET "/api/records?pending=true" "$TOKEN_A" "" | jlen)" "1"
check "未指派时admin2也可见" "$(api GET "/api/records?pending=true" "$TOKEN_A2" "" | jlen)" "1"

echo "=== 4. 审核分配：指派后只有对应管理员可见 ==="
AS=$(api PUT "/api/review-assignments/$STAFF_ID" "$TOKEN_A" "{\"adminId\":$ADMIN_ID}")
check "指派小张→管家A" "$(echo "$AS" | jget "d['code']")" 0
IMG2=$(up "$TOKEN_S" "$TMP.png" image/png | jget "d['data']['path']")
SB2=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"800.00\",\"imagePath\":\"$IMG2\"}")
SB2ID=$(echo "$SB2" | jget "d['data']['id']")
check "指派后A可见" "$(api GET "/api/records?pending=true" "$TOKEN_A" "" | jlen)" "2"
check "指派后admin2不可见小张的新单" "$(api GET "/api/records?pending=true" "$TOKEN_A2" "" | jlen)" "0"

echo "=== 5. 审批（定日期+渠道，人物沿用提交人账号） ==="
AP=$(api POST "/api/records/$SB2ID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"channelId\":$HUA,\"amount\":\"800.00\"}")
check "审批通过(不选人物)" "$(echo "$AP" | jget "d['code']")" 0
check "管理员视角渠道=花呗" "$(echo "$AP" | jget "d['data']['channelName']")" "花呗"
check "审批后人物=提交人账号" "$(echo "$AP" | jget "d['data']['personName']")" "小张"
MEMBER_VIEW=$(api GET "/api/records/$SB2ID" "$TOKEN_S" "")
check "成员看得到人物" "$(echo "$MEMBER_VIEW" | jget "d['data']['personName']")" "小张"
check "成员看得到自己选的渠道" "$(echo "$MEMBER_VIEW" | jget "d['data']['channelName']")" "花呗"
# 早期版本的 App 审批时会带人物：显式指定仍然生效
APX=$(api POST "/api/records/$SBID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-24 12:00:00\",\"personId\":$PID,\"channelId\":$HUA}")
check "显式指定人物仍生效" "$(echo "$APX" | jget "d['data']['personName']")" "张三"
check "进入12月日历(管理员)" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | jlen)" "2"
check "已审核列表(管理员A)" "$(api GET "/api/records?reviewed=true" "$TOKEN_A" "" | jlen)" "2"
check "已审核列表对admin2同样可见" "$(api GET "/api/records?reviewed=true" "$TOKEN_A2" "" | jlen)" "2"

echo "=== 6. 驳回 → 原因可见 → 重新提交 ==="
IMG3=$(up "$TOKEN_S" "$TMP.png" image/png | jget "d['data']['path']")
SB3=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"900.00\",\"imagePath\":\"$IMG3\"}")
SB3ID=$(echo "$SB3" | jget "d['data']['id']")
check "驳回" "$(api POST "/api/records/$SB3ID/reject" "$TOKEN_A" "{\"reason\":\"金额对不上\"}" | jget "d['code']")" 0
check "成员看到驳回原因" "$(api GET "/api/records?mine=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['status']=='REJECTED' and x['rejectReason']=='金额对不上' for x in d['data']))")" "True"

echo "=== 7. 待办隐私（只有自己可见） ==="
TD=$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"title\":\"催张三结账\",\"occurAt\":\"2027-02-10 09:00:00\",\"remark\":\"花呗 1200 元\"}")
check "成员建待办(无金额+名称)=0" "$(echo "$TD" | jget "d['code']")" 0
check "自己的未来列表含待办" "$(api GET "/api/records?future=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "1"
check "管理员看不到他人待办" "$(api GET "/api/records?future=true" "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "0"
check "待办无事项被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"occurAt\":\"2027-02-10 09:00:00\"}" | jget "d['code']")" 40000

echo "=== 8. 管理员：直接添加（关联账号+渠道+日期+截图，直接生效）/ 提交审核 ==="
IMG_A=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
AB=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"30000.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"imagePath\":\"$IMG_A\"}")
check "管理员直接添加=APPROVED" "$(echo "$AB" | jget "d['data']['status']")" "APPROVED"
check "直接添加的人物=关联账号" "$(echo "$AB" | jget "d['data']['personName']")" "小张"
check "直接添加缺截图=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\"}" | jget "d['code']")" 40000
check "直接添加缺日期=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"imagePath\":\"$IMG_A\"}" | jget "d['code']")" 40000
check "关联不存在的账号=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":999999999,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"imagePath\":\"$IMG_A\"}" | jget "d['code']")" 40000
check "成员不能直接添加=403" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"imagePath\":\"$IMG\"}" | jget "d['code']")" 40301
SUBA=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"66.00\",\"imagePath\":\"$IMG_A\"}")
check "管理员提交审核=PENDING" "$(echo "$SUBA" | jget "d['data']['status']")" "PENDING"
check "管理员提交的人物=自己账号" "$(echo "$SUBA" | jget "d['data']['personName']")" "管家A"

echo "=== 9. 参数校验 ==="
check "金额3位小数被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"123.456\",\"imagePath\":\"$IMG\"}" | jget "d['code']")" 40000
check "成员查待审核=403" "$(api GET "/api/records?pending=true" "$TOKEN_S" "" | jget "d['code']")" 40301
check "重复用户名=409" "$(api POST /api/members "$TOKEN_A" "{\"username\":\"admin2$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"x\",\"role\":\"MEMBER\"}" | jget "d['code']")" 40901

echo "=== 10. 角色管理 + 最后管理员保护 ==="
NEWBIE=$(api POST /api/members "$TOKEN_A" "{\"username\":\"newbie$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"新人\",\"role\":\"MEMBER\"}" | jget "d['data']['id']")
check "提升成员为管理员" "$(api PUT "/api/members/$NEWBIE/role" "$TOKEN_A" "{\"role\":\"ADMIN\"}" | jget "d['data']['role']")" "ADMIN"
check "降级回成员" "$(api PUT "/api/members/$NEWBIE/role" "$TOKEN_A" "{\"role\":\"MEMBER\"}" | jget "d['data']['role']")" "MEMBER"
# 独立租户验证最后管理员保护
RT=$(api POST /api/auth/register "" "{\"username\":\"solo$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"独苗\",\"mode\":\"CREATE\",\"tenantName\":\"独苗租户\"}")
SOLO_ID=$(echo "$RT" | jget "d['data']['member']['id']")
SOLO_TOK=$(echo "$RT" | jget "d['data']['accessToken']")
check "唯一管理员降级被拒" "$(api PUT "/api/members/$SOLO_ID/role" "$SOLO_TOK" "{\"role\":\"MEMBER\"}" | jget "d['code']")" 40000
check "关联其它租户的账号=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$SOLO_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"imagePath\":\"$IMG_A\"}" | jget "d['code']")" 40000

echo "=== 11. 资料 / 改密 ==="
# 重新登录拿全新令牌（贴近真实场景）
TOKEN_S=$(api POST /api/auth/login "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['data']['accessToken']")
check "改昵称" "$(api PUT /api/auth/profile "$TOKEN_S" "{\"displayName\":\"小张改\"}" | jget "d['data']['displayName']")" "小张改"
check "改昵称后账目人物跟随" "$(api GET "/api/records/$SB2ID" "$TOKEN_S" "" | jget "d['data']['personName']")" "小张改"
check "原密码错被拒" "$(api PUT /api/auth/password "$TOKEN_S" "{\"oldPassword\":\"wrong-pass\",\"newPassword\":\"NEWpw12345678\"}" | jget "d['code']")" 40101
CHG_RAW=$(curl -s -X PUT "$BASE/api/auth/password" -H "Authorization: Bearer $TOKEN_S" -H "Content-Type: application/json" --trace-ascii /tmp/one-chg-trace.txt -d '{"oldPassword":"ONEpw12345678","newPassword":"NEWpw12345678"}')
echo "TRACE-请求体: $(grep -E "^[0-9a-f]{4}: (O|N|7b)" /tmp/one-chg-trace.txt | head -3 | tr -d "\n")"
check "改密成功" "$(echo "$CHG_RAW" | jget "d['code']")" 0
check "旧密码登录失败" "$(api POST /api/auth/login "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['code']")" 40101
sleep 1
LOGIN_RAW=$(api POST /api/auth/login "" "{\"username\":\"staff$SUF\",\"password\":\"NEWpw12345678\"}")
check "新密码登录成功" "$(echo "$LOGIN_RAW" | jget "d['code']")" 0
TOKEN_S=$(echo "$LOGIN_RAW" | jget "d['data']['accessToken']")

echo "=== 12. 聊天 ==="
CS=$(api POST /api/chat/conversations "$TOKEN_S" "{\"peerChatId\":\"$CHAT_A\"}")
check "成员按chatId建会话" "$(echo "$CS" | jget "d['code']")" 0
CONV=$(echo "$CS" | jget "d['data']['id']")
check "对方名字正确" "$(echo "$CS" | jget "d['data']['peerName']")" "管家A"
SM=$(api POST /api/chat/messages "$TOKEN_S" "{\"conversationId\":$CONV,\"content\":\"这周转你5000，查收\"}")
check "发消息" "$(echo "$SM" | jget "d['code']")" 0
check "管理员拉到消息" "$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A" "" | jlen)" "1"
check "消息内容正确" "$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A" "" | jget "d['data'][0]['content']")" "这周转你5000，查收"
check "非参与者查看=404" "$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A2" "" | jget "d['code']")" 40400
check "会话列表含对方" "$(api GET /api/chat/conversations "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['peerName']=='小张改' for x in d['data']))")" "True"
check "不能和自己会话" "$(api POST /api/chat/conversations "$TOKEN_S" "{\"peerChatId\":\"$CHAT_S\"}" | jget "d['code']")" 40000

echo
echo "========== 结果: $pass 通过 / $fail 失败 =========="
rm -f "$TMP.png"
exit $fail
