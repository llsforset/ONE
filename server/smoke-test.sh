#!/usr/bin/env bash
# ONE server 冒烟测试
# 覆盖：认证/租户隔离/权限/账单提交(渠道+金额+转账日期，截图选填，人物=账号)/管理员直接添加(关联人+转账/还款时间)/审批填还款时间/
#       账目详情页修改(渠道/金额/转账还款时间/结算状态/材料，仅管理员、仅已审核账单)/
#       日历转账日+还款日都有事件(仅管理员可见还款日)/成员只看自己的账单/审核分配/待审核可见性/聊天/待办隐私/用户管理/参数校验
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
# 人物预设已下线：人物=账号，手写姓名在直接添加时自动建档
check "人物预设接口已下线" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_A" "$BASE/api/persons")" 404

echo "=== 2. 成员加入 + 账单提交（渠道+金额+转账日期必填，截图选填，人物自动=提交人账号） ==="
RS=$(api POST /api/auth/register "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"小张\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN\"}")
TOKEN_S=$(echo "$RS" | jget "d['data']['accessToken']")
STAFF_ID=$(echo "$RS" | jget "d['data']['member']['id']")
CHAT_S=$(echo "$RS" | jget "d['data']['member']['chatId']")
check "成员加入" "$(echo "$RS" | jget "d['code']")" 0
NB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"amount\":\"500.00\"}")
check "缺渠道提交=400" "$(echo "$NB" | jget "d['code']")" 40000
IMG=$(up "$TOKEN_S" "$TMP.png" image/png | jget "d['data']['path']")
# 成员提交时不带截图；还款时间只由管理员填，提交时带了也被忽略
SB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"500.00\",\"occurAt\":\"2026-12-20 10:00:00\",\"repayAt\":\"2027-01-20 10:00:00\"}")
check "成员填渠道+金额+转账日期提交=0" "$(echo "$SB" | jget "d['code']")" 0
SBID=$(echo "$SB" | jget "d['data']['id']")
check "状态=PENDING" "$(echo "$SB" | jget "d['data']['status']")" "PENDING"
check "成员视角渠道=花呗(自选可见)" "$(echo "$SB" | jget "d['data']['channelName']")" "花呗"
check "人物=提交人账号名(自动绑定)" "$(echo "$SB" | jget "d['data']['personName']")" "小张"
check "转账时间=提交时填写" "$(echo "$SB" | jget "d['data']['occurAt']")" "2026-12-20 10:00:00"
check "提交时填的还款时间被忽略" "$(echo "$SB" | jget "d['data']['repayAt']")" "None"
check "PENDING不进日历" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | jlen)" "0"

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

echo "=== 5. 审批（管理员填还款时间，可修正转账时间/渠道/金额；人物沿用提交人账号） ==="
check "审批缺还款时间=400" "$(api POST "/api/records/$SB2ID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"channelId\":$HUA}" | jget "d['code']")" 40000
check "还款早于转账=400" "$(api POST "/api/records/$SB2ID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"repayAt\":\"2026-12-01 00:00:00\",\"channelId\":$HUA}" | jget "d['code']")" 40000
AP=$(api POST "/api/records/$SB2ID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"repayAt\":\"2027-01-10 12:00:00\",\"channelId\":$HUA,\"amount\":\"800.00\"}")
check "审批通过(不选人物)" "$(echo "$AP" | jget "d['code']")" 0
check "管理员视角渠道=花呗" "$(echo "$AP" | jget "d['data']['channelName']")" "花呗"
check "审批后人物=提交人账号" "$(echo "$AP" | jget "d['data']['personName']")" "小张"
check "还款时间已记录" "$(echo "$AP" | jget "d['data']['repayAt']")" "2027-01-10 12:00:00"
MEMBER_VIEW=$(api GET "/api/records/$SB2ID" "$TOKEN_S" "")
check "成员看得到人物" "$(echo "$MEMBER_VIEW" | jget "d['data']['personName']")" "小张"
check "成员看得到自己选的渠道" "$(echo "$MEMBER_VIEW" | jget "d['data']['channelName']")" "花呗"
check "成员看不到还款时间" "$(echo "$MEMBER_VIEW" | jget "d['data']['repayAt']")" "None"
check "还款日所在月份(1月)也返回该账单" "$(api GET "/api/records?month=2027-01" "$TOKEN_A" "" | jlen)" "1"
check "成员的日历不按还款日返回(1月无账单)" "$(api GET "/api/records?month=2027-01" "$TOKEN_S" "" | python3 -c "import json,sys; print(sum(1 for x in json.load(sys.stdin)['data'] if x['type']=='BILL'))")" "0"
check "成员的月视图里没有还款时间字段值" "$(api GET "/api/records?month=2026-12" "$TOKEN_S" "" | python3 -c "import json,sys; print(all(x['repayAt'] is None for x in json.load(sys.stdin)['data'] if x['type']=='BILL'))")" "True"
# 不填转账时间则沿用提交时的值，人物仍是提交人账号
APX=$(api POST "/api/records/$SBID/approve" "$TOKEN_A" "{\"repayAt\":\"2027-01-05 12:00:00\",\"channelId\":$HUA}")
check "不填转账时间=沿用提交值" "$(echo "$APX" | jget "d['data']['occurAt']")" "2026-12-20 10:00:00"
check "审批不选人物时仍是提交人账号" "$(echo "$APX" | jget "d['data']['personName']")" "小张"
check "进入12月日历(管理员)" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | jlen)" "2"
check "还款日所在月份(1月)=2条" "$(api GET "/api/records?month=2027-01" "$TOKEN_A" "" | jlen)" "2"
check "已审核列表(管理员A)" "$(api GET "/api/records?reviewed=true" "$TOKEN_A" "" | jlen)" "2"
check "已审核列表对admin2同样可见" "$(api GET "/api/records?reviewed=true" "$TOKEN_A2" "" | jlen)" "2"

echo "=== 6. 驳回 → 原因可见 → 重新提交 ==="
# 不填转账时间：默认当前时刻
SB3=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"900.00\"}")
SB3ID=$(echo "$SB3" | jget "d['data']['id']")
check "不填转账时间=默认当前时刻" "$(echo "$SB3" | jget "d['data']['occurAt'] is not None")" "True"
check "驳回" "$(api POST "/api/records/$SB3ID/reject" "$TOKEN_A" "{\"reason\":\"金额对不上\"}" | jget "d['code']")" 0
check "成员看到驳回原因" "$(api GET "/api/records?mine=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['status']=='REJECTED' and x['rejectReason']=='金额对不上' for x in d['data']))")" "True"

echo "=== 7. 待办隐私（只有自己可见） ==="
TD=$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"title\":\"催张三结账\",\"occurAt\":\"2027-02-10 09:00:00\",\"remark\":\"花呗 1200 元\",\"note\":\"带身份证\"}")
check "成员建待办(无金额+名称)=0" "$(echo "$TD" | jget "d['code']")" 0
check "待办备注已保存" "$(echo "$TD" | jget "d['data']['note']")" "带身份证"
check "自己的未来列表含待办" "$(api GET "/api/records?future=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "1"
check "管理员看不到他人待办" "$(api GET "/api/records?future=true" "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "0"
check "待办无事项被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"occurAt\":\"2027-02-10 09:00:00\"}" | jget "d['code']")" 40000

echo "=== 8. 管理员：直接添加（关联人+渠道+转账时间+还款时间，直接生效） ==="
IMG_A=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
AB=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"30000.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\",\"imagePath\":\"$IMG_A\"}")
ABID=$(echo "$AB" | jget "d['data']['id']")
check "管理员直接添加=APPROVED" "$(echo "$AB" | jget "d['data']['status']")" "APPROVED"
check "直接添加默认未结算" "$(echo "$AB" | jget "d['data']['settlement']")" "UNSETTLED"
check "直接添加的人物=关联账号" "$(echo "$AB" | jget "d['data']['personName']")" "小张"
check "直接添加的还款时间" "$(echo "$AB" | jget "d['data']['repayAt']")" "2026-12-21 09:00:00"
check "直接添加缺还款时间=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\"}" | jget "d['code']")" 40000
check "直接添加缺转账时间=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"repayAt\":\"2026-12-21 09:00:00\"}" | jget "d['code']")" 40000
check "直接添加还款早于转账=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-21 09:00:00\",\"repayAt\":\"2026-12-01 09:00:00\"}" | jget "d['code']")" 40000
check "关联不存在的账号=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":999999999,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\"}" | jget "d['code']")" 40000
check "成员不能直接添加=403" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\",\"imagePath\":\"$IMG\"}" | jget "d['code']")" 40301
check "成员手写关联人也是直接添加=403" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"personName\":\"李四\",\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\"}" | jget "d['code']")" 40301
# 手写关联人：没有账号也能直接添加，人物自动建档；还款日在另一月份，两个月份都要能看到
MP=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"李四$SUF\",\"channelId\":$HUA,\"amount\":\"88.00\",\"occurAt\":\"2026-12-03 09:00:00\",\"repayAt\":\"2027-02-05 09:00:00\"}")
MPID=$(echo "$MP" | jget "d['data']['id']")
check "手写关联人直接添加=APPROVED" "$(echo "$MP" | jget "d['data']['status']")" "APPROVED"
check "手写关联人的人物=手写名字" "$(echo "$MP" | jget "d['data']['personName']")" "李四$SUF"
check "转账日与还款日都在12月" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data']}; print($ABID in ids and $MPID in ids)")" "True"
check "只有还款日落在的月份(2月)也返回" "$(api GET "/api/records?month=2027-02" "$TOKEN_A" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print(ids=={$MPID})")" "True"
check "成员的2月只有自己的待办、没有按还款日带出的账单" "$(api GET "/api/records?month=2027-02" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print(all(x['type']!='BILL' for x in d) and len(d)>0)")" "True"
# 再用同一个手写姓名添加：复用同一条人物，不重复建档
MP2=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"李四$SUF\",\"channelId\":$HUA,\"amount\":\"9.00\",\"occurAt\":\"2026-12-04 09:00:00\",\"repayAt\":\"2027-02-06 09:00:00\"}")
check "同名手写关联人复用同一人物" "$(echo "$MP2" | jget "d['data']['personId']")" "$(echo "$MP" | jget "d['data']['personId']")"
check "没有任何关联人的账单仍走提交审核" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"66.00\"}" | jget "d['data']['status']")" "PENDING"

echo "=== 8b. 成员只看自己的账单（日历、未来列表、详情、图片都只限自己名下的） ==="
IMG_O=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
OID=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"王五$SUF\",\"channelId\":$HUA,\"amount\":\"77.00\",\"occurAt\":\"2026-12-05 09:00:00\",\"repayAt\":\"2026-12-25 09:00:00\",\"imagePath\":\"$IMG_O\"}" | jget "d['data']['id']")
check "管理员的12月日历有别人名下的账单" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print({$MPID,$OID} <= ids)")" "True"
check "成员的12月日历只有自己名下的账单" "$(api GET "/api/records?month=2026-12" "$TOKEN_S" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print(ids=={$SBID,$SB2ID,$ABID})")" "True"
check "成员的未来列表没有别人的账单" "$(api GET "/api/records?future=true" "$TOKEN_S" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print(ids <= {$SBID,$SB2ID,$ABID})")" "True"
check "成员看不到别人名下已审核账单的详情=404" "$(api GET "/api/records/$OID" "$TOKEN_S" "" | jget "d['code']")" 40400
check "成员拿不到别人名下账单的图片=404" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_S" "$BASE/api/records/$OID/image")" 404
check "管理员能看别人名下账单的图片" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_A" "$BASE/api/records/$OID/image")" 200
check "挂在自己账号下的账单(管理员直接添加)成员能看" "$(api GET "/api/records/$ABID" "$TOKEN_S" "" | jget "d['code']")" 0

echo "=== 9. 参数校验 ==="
check "金额3位小数被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"123.456\",\"imagePath\":\"$IMG\"}" | jget "d['code']")" 40000
check "账单金额为0被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"0.00\"}" | jget "d['code']")" 40000
check "账单金额为负被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"-5.00\"}" | jget "d['code']")" 40000
# 早期 App 记待办时会带 amount=0，不能被金额下限拦住
check "待办带amount=0可保存" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"title\":\"旧版App待办\",\"amount\":\"0\",\"occurAt\":\"2027-03-01 09:00:00\"}" | jget "d['code']")" 0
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
check "关联其它租户的账号=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$SOLO_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\",\"imagePath\":\"$IMG_A\"}" | jget "d['code']")" 40000
check "跨租户账号直接添加不落库" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | python3 -c "import json,sys,decimal; print(sum(1 for x in json.load(sys.stdin, parse_float=decimal.Decimal)['data'] if x['type']=='BILL' and decimal.Decimal(str(x['amount']))==decimal.Decimal('1.00')))")" "0"

echo "=== 10b. 账目详情页：管理员修改已审核账单（PUT /api/records/{id}） ==="
XYK=$(echo "$CHS" | python3 -c "import json,sys; print([x['id'] for x in json.load(sys.stdin)['data'] if x['name']=='信用卡'][0])")
TDID=$(echo "$TD" | jget "d['data']['id']")
check "成员修改账单=403" "$(api PUT "/api/records/$ABID" "$TOKEN_S" '{"settlement":"SETTLED"}' | jget "d['code']")" 40301
check "跨租户修改=404" "$(api PUT "/api/records/$ABID" "$SOLO_TOK" '{"settlement":"SETTLED"}' | jget "d['code']")" 40400
UB=$(api PUT "/api/records/$ABID" "$TOKEN_A" "{\"settlement\":\"SETTLED\",\"repayAt\":\"2026-12-25 10:00:00\",\"amount\":\"29999.50\",\"channelId\":$XYK}")
check "修改结算状态" "$(echo "$UB" | jget "d['data']['settlement']")" "SETTLED"
check "修改还款时间" "$(echo "$UB" | jget "d['data']['repayAt']")" "2026-12-25 10:00:00"
check "修改金额" "$(echo "$UB" | jget "d['data']['amount']")" "29999.50"
check "修改渠道" "$(echo "$UB" | jget "d['data']['channelName']")" "信用卡"
check "未传字段保持不变(转账时间)" "$(echo "$UB" | jget "d['data']['occurAt']")" "2026-12-01 09:00:00"
check "修改结果已落库" "$(api GET "/api/records/$ABID" "$TOKEN_A" "" | jget "d['data']['settlement']")" "SETTLED"
check "还款早于转账=400" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"repayAt":"2026-11-30 00:00:00"}' | jget "d['code']")" 40000
check "金额为0=400" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"amount":"0"}' | jget "d['code']")" 40000
check "金额3位小数=400" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"amount":"1.234"}' | jget "d['code']")" 40000
check "非法结算状态=400" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"settlement":"PAID"}' | jget "d['code']")" 40000
check "被驳回的账单不可修改=400" "$(api PUT "/api/records/$SB3ID" "$TOKEN_A" '{"settlement":"SETTLED"}' | jget "d['code']")" 40000
check "待办不可修改=400" "$(api PUT "/api/records/$TDID" "$TOKEN_A" '{"settlement":"SETTLED"}' | jget "d['code']")" 40000
check "添加时材料不存在=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\",\"imagePath\":\"209901/not-exist.png\"}" | jget "d['code']")" 40000
check "修改时材料不存在=400" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"imagePath":"209901/not-exist.png"}' | jget "d['code']")" 40000
check "移除材料" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"removeImage":true}' | jget "d['data']['imagePath']")" "None"
check "移除后图片接口=404" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_A" "$BASE/api/records/$ABID/image")" 404
check "旧结算接口仍可用(兼容旧版App)" "$(api PUT "/api/records/$ABID/settlement" "$TOKEN_A" '{"settled":false}' | jget "d['data']['settlement']")" "UNSETTLED"
# 可见性：成员只能看自己的记录（自己提交的，或挂在自己账号人物下的），别人名下的账单即使已审核也不行
PBID=$(api POST /api/records "$TOKEN_A2" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"5.00\"}" | jget "d['data']['id']")
check "成员看不到别人名下已审核账单(手写人物)=404" "$(api GET "/api/records/$MPID" "$TOKEN_S" "" | jget "d['code']")" 40400
check "成员看不到他人待审核账单=404" "$(api GET "/api/records/$PBID" "$TOKEN_S" "" | jget "d['code']")" 40400
check "成员拿不到他人待审核账单的图片=404" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_S" "$BASE/api/records/$PBID/image")" 404
check "提交人自己可看" "$(api GET "/api/records/$PBID" "$TOKEN_A2" "" | jget "d['code']")" 0
check "管理员可看" "$(api GET "/api/records/$PBID" "$TOKEN_A" "" | jget "d['code']")" 0
# 还款提醒时间：审批 / 直接添加 / 修改时都能单独设；成员端看不到
SB4ID=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"15.00\"}" | jget "d['data']['id']")
AR=$(api POST "/api/records/$SB4ID/approve" "$TOKEN_A" "{\"repayAt\":\"2027-03-10 12:00:00\",\"channelId\":$HUA,\"repayRemindAt\":\"2027-03-09 09:00:00\"}")
check "审批时设置还款提醒时间" "$(echo "$AR" | jget "d['data']['repayRemindAt']")" "2027-03-09 09:00:00"
check "成员看不到还款提醒时间" "$(api GET "/api/records/$SB4ID" "$TOKEN_S" "" | jget "d['data']['repayRemindAt']")" "None"
check "成员 me 返回自己的 personId（总览只看自己的账）" "$(api GET /api/auth/me "$TOKEN_S" "" | jget "d['data']['personId']")" "$(echo "$AP" | jget "d['data']['personId']")"
DR=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"16.00\",\"occurAt\":\"2027-03-01 09:00:00\",\"repayAt\":\"2027-03-20 09:00:00\",\"repayRemindAt\":\"2027-03-19 09:00:00\"}")
check "直接添加时设置还款提醒时间" "$(echo "$DR" | jget "d['data']['repayRemindAt']")" "2027-03-19 09:00:00"
check "过去的还款提醒时间=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"16.00\",\"occurAt\":\"2027-03-01 09:00:00\",\"repayAt\":\"2027-03-20 09:00:00\",\"repayRemindAt\":\"2026-01-01 09:00:00\"}" | jget "d['code']")" 40000
check "修改：设置还款提醒时间" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"repayRemindAt":"2027-02-01 09:00:00"}' | jget "d['data']['repayRemindAt']")" "2027-02-01 09:00:00"
check "修改：同时设置和清除=400" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"repayRemindAt":"2027-02-01 09:00:00","clearRepayRemind":true}' | jget "d['code']")" 40000
check "修改：关闭还款提醒" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"clearRepayRemind":true}' | jget "d['data']['repayRemindAt']")" "None"
check "关闭后已落库" "$(api GET "/api/records/$ABID" "$TOKEN_A" "" | jget "d['data']['repayRemindAt']")" "None"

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
