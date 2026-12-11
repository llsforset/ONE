#!/usr/bin/env bash
# ONE server 冒烟测试
# 只测「挂了就得马上修」的：主流程走得通、权限和租户边界、成员的可见范围、几个容易回归的业务规则
# （旧版 App 兼容、必须显式置空的字段、结算和还款互不影响、保留期判定、重复待办）。
# 不进冒烟的：同一个响应里逐字段回显、同一个校验在不同接口各测一遍、已经下线的功能。
# 相关联的几项合成一项比元组，失败时照样看得出是哪个字段不对。
# 覆盖：认证/租户隔离/权限/账单提交→审批/驳回/直接添加/账目详情修改/审核分配/成员只看自己的账单/待办隐私/
#       待办编辑·完成·重复/聊天与已读/长连接推送与数据实时同步/改关联人一起改/当前未还/保留期/角色管理/两种视图（默认报销、管理员打开账目）/收款方名单/用户 ID 保护名单/一笔账多张材料/使用反馈（含红点）/备注名称/删除账号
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

echo "=== 1. 管理员注册 + 基本信息 ==="
RA=$(api POST /api/auth/register "" "{\"username\":\"boss$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"管家A\",\"mode\":\"CREATE\",\"tenantName\":\"测试租户A\"}")
TOKEN_A=$(echo "$RA" | jget "d['data']['accessToken']")
ADMIN_ID=$(echo "$RA" | jget "d['data']['member']['id']")
CHAT_A=$(echo "$RA" | jget "d['data']['member']['chatId']")
JOIN=$(echo "$RA" | jget "d['data']['member']['joinCode']")
check "注册租户A管理员" "$(echo "$RA" | jget "d['code']")" 0
CHS=$(api GET /api/channels "$TOKEN_A" "")
check "渠道种子=花呗+信用卡" "$(echo "$CHS" | python3 -c "import json,sys; names=[x['name'] for x in json.load(sys.stdin)['data']]; print('花呗' in names and '信用卡' in names)")" "True"
HUA=$(echo "$CHS" | python3 -c "import json,sys; print([x['id'] for x in json.load(sys.stdin)['data'] if x['name']=='花呗'][0])")
XYK=$(echo "$CHS" | python3 -c "import json,sys; print([x['id'] for x in json.load(sys.stdin)['data'] if x['name']=='信用卡'][0])")

echo "=== 2. 成员加入 + 账单提交（人物=提交人账号；还款时间只由管理员填） ==="
RS=$(api POST /api/auth/register "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"小张\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN\"}")
TOKEN_S=$(echo "$RS" | jget "d['data']['accessToken']")
STAFF_ID=$(echo "$RS" | jget "d['data']['member']['id']")
CHAT_S=$(echo "$RS" | jget "d['data']['member']['chatId']")
check "成员加入" "$(echo "$RS" | jget "d['code']")" 0
# 新加入的成员默认是报销视图：提交账单被拒；管理员给 TA 打开账目视图之后，后面的流程才用得上账单
check "新加入的成员默认是报销视图：提交账单=403" "$(echo "$RS" | jget "d['data']['member']['simpleView']"):$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"1.00\"}" | jget "d['code']")" "True:40301"
SVOPEN=$(api PUT "/api/members/$STAFF_ID/simple-view" "$TOKEN_A" '{"simpleView":false}')
check "管理员给成员打开账目视图" "$(echo "$SVOPEN" | jget "(d['code'], d['data']['simpleView'], d['data']['id'])")" "(0, False, $STAFF_ID)"
check "缺渠道提交=400" "$(api POST /api/records "$TOKEN_S" '{"type":"BILL","amount":"500.00"}' | jget "d['code']")" 40000
# 提交时带了还款时间也被忽略
SB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"500.00\",\"occurAt\":\"2026-12-20 10:00:00\",\"repayAt\":\"2027-01-20 10:00:00\"}")
SBID=$(echo "$SB" | jget "d['data']['id']")
check "成员提交账单=PENDING" "$(echo "$SB" | jget "(d['code'], d['data']['status'])")" "(0, 'PENDING')"
check "人物=提交人账号名(自动绑定)" "$(echo "$SB" | jget "d['data']['personName']")" "小张"
check "提交时填的还款时间被忽略" "$(echo "$SB" | jget "d['data']['repayAt']")" "None"
check "PENDING不进日历" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | jlen)" "0"

echo "=== 3. 审核分配：没指派时所有管理员都看得到，指派后只有对应的看得到 ==="
CA=$(api POST /api/members "$TOKEN_A" "{\"username\":\"admin2$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"二号管理员\",\"role\":\"ADMIN\"}")
TOKEN_A2=$(api POST /api/auth/login "" "{\"username\":\"admin2$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['data']['accessToken']")
check "admin2 建号后可登录" "$(echo "$TOKEN_A2" | wc -c | tr -d ' ' | awk '{print ($1>50)?1:0}')" 1
check "未指派时admin2也可见待审核" "$(api GET "/api/records?pending=true" "$TOKEN_A2" "" | jlen)" "1"
AS=$(api PUT "/api/review-assignments/$STAFF_ID" "$TOKEN_A" "{\"adminId\":$ADMIN_ID}")
IMG2=$(up "$TOKEN_S" "$TMP.png" image/png | jget "d['data']['path']")
SB2=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"800.00\",\"imagePath\":\"$IMG2\"}")
SB2ID=$(echo "$SB2" | jget "d['data']['id']")
check "指派后管家A可见待审核(2条)" "$(api GET "/api/records?pending=true" "$TOKEN_A" "" | jlen)" "2"
check "指派后admin2看不到小张的新单" "$(api GET "/api/records?pending=true" "$TOKEN_A2" "" | jlen)" "0"

echo "=== 4. 审批（管理员填还款时间；人物沿用提交人账号） ==="
check "审批：还款早于转账=400" "$(api POST "/api/records/$SB2ID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"repayAt\":\"2026-12-01 00:00:00\",\"channelId\":$HUA}" | jget "d['code']")" 40000
AP=$(api POST "/api/records/$SB2ID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"repayAt\":\"2027-01-10 12:00:00\",\"channelId\":$HUA,\"amount\":\"800.00\"}")
check "审批通过、记下还款时间、人物仍是提交人" "$(echo "$AP" | jget "(d['code'], d['data']['repayAt'], d['data']['personName'])")" "(0, '2027-01-10 12:00:00', '小张')"
check "成员看不到还款时间" "$(api GET "/api/records/$SB2ID" "$TOKEN_S" "" | jget "d['data']['repayAt']")" "None"
check "还款日所在月份(1月)也返回该账单" "$(api GET "/api/records?month=2027-01" "$TOKEN_A" "" | jlen)" "1"
check "成员的日历不按还款日返回(1月无账单)" "$(api GET "/api/records?month=2027-01" "$TOKEN_S" "" | python3 -c "import json,sys; print(sum(1 for x in json.load(sys.stdin)['data'] if x['type']=='BILL'))")" "0"
# 不填转账时间则沿用提交时的值
APX=$(api POST "/api/records/$SBID/approve" "$TOKEN_A" "{\"repayAt\":\"2027-01-05 12:00:00\",\"channelId\":$HUA}")
check "已审核账单进日历(12月2条)" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | jlen)" "2"
check "已审核列表(管理员A)" "$(api GET "/api/records?reviewed=true" "$TOKEN_A" "" | jlen)" "2"

echo "=== 5. 驳回 → 原因对提交人可见 ==="
# 不填转账时间：默认当前时刻
SB3=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"900.00\"}")
SB3ID=$(echo "$SB3" | jget "d['data']['id']")
check "驳回" "$(api POST "/api/records/$SB3ID/reject" "$TOKEN_A" "{\"reason\":\"金额对不上\"}" | jget "d['code']")" 0
check "成员看到驳回原因" "$(api GET "/api/records?mine=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['status']=='REJECTED' and x['rejectReason']=='金额对不上' for x in d['data']))")" "True"

echo "=== 6. 待办隐私（只有自己可见） ==="
TD=$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"title\":\"催张三结账\",\"occurAt\":\"2027-02-10 09:00:00\",\"remark\":\"花呗 1200 元\"}")
TDID=$(echo "$TD" | jget "d['data']['id']")
check "成员建待办" "$(echo "$TD" | jget "d['code']")" 0
check "自己的未来列表含待办" "$(api GET "/api/records?future=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "1"
check "管理员看不到他人待办" "$(api GET "/api/records?future=true" "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "0"

echo "=== 7. 管理员直接添加（关联人+转账/还款时间，无需审核直接生效） ==="
IMG_A=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
# 实时同步：管家A记一笔，同租户另一个管理员开着的长连接上要收到「数据变了」的信号（信号里不带内容）
curl -s -N -m 8 -H "Authorization: Bearer $TOKEN_A2" "$BASE/api/push/stream" > "$TMP.sse2" 2>/dev/null &
SSE2_PID=$!
for i in 1 2 3 4 5 6; do [ -s "$TMP.sse2" ] && break; sleep 0.5; done
AB=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"30000.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\",\"imagePath\":\"$IMG_A\"}")
ABID=$(echo "$AB" | jget "d['data']['id']")
check "直接添加：已生效、默认未结算未还款、人物=关联账号" "$(echo "$AB" | jget "(d['data']['status'], d['data']['settlement'], d['data']['repayment'], d['data']['personName'])")" "('APPROVED', 'UNSETTLED', 'UNPAID', '小张')"
sleep 1
check "账单变动实时通知到另一个管理员的长连接" "$(grep -c "\"type\":\"records\"" "$TMP.sse2"):$(grep -c "\"content\":\"\"" "$TMP.sse2")" "1:1"
kill $SSE2_PID 2>/dev/null; wait $SSE2_PID 2>/dev/null
check "成员不能直接添加=403" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\"}" | jget "d['code']")" 40301
# 手写关联人：没有账号也能直接添加，人物自动建档；还款日在另一月份，那个月份也要看得到
MP=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"李四$SUF\",\"channelId\":$HUA,\"amount\":\"88.00\",\"occurAt\":\"2026-12-03 09:00:00\",\"repayAt\":\"2027-02-05 09:00:00\"}")
MPID=$(echo "$MP" | jget "d['data']['id']")
check "手写关联人直接添加：已生效、人物=手写名字" "$(echo "$MP" | jget "(d['data']['status'], d['data']['personName'])")" "('APPROVED', '李四$SUF')"
check "只有还款日落在的月份(2月)也返回" "$(api GET "/api/records?month=2027-02" "$TOKEN_A" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print(ids=={$MPID})")" "True"
# 再用同一个手写姓名添加：复用同一条人物，不重复建档
MP2=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"李四$SUF\",\"channelId\":$HUA,\"amount\":\"9.00\",\"occurAt\":\"2026-12-04 09:00:00\",\"repayAt\":\"2027-02-06 09:00:00\"}")
check "同名手写关联人复用同一人物" "$(echo "$MP2" | jget "d['data']['personId']")" "$(echo "$MP" | jget "d['data']['personId']")"
MP2ID=$(echo "$MP2" | jget "d['data']['id']")
# 改关联人：改其中一笔，同一个人物名下的账单一起改（手写人物改成新名字 = 给人物改名，人物还是同一条）
api PUT "/api/records/$MPID" "$TOKEN_A" "{\"personName\":\"李四改$SUF\"}" >/dev/null
check "改关联人：同一人物的账单一起改" "$(api GET "/api/records/$MP2ID" "$TOKEN_A" "" | jget "(d['data']['personName'], d['data']['personId'], d['data']['personRecordCount'])")" "('李四改$SUF', $(echo "$MP" | jget "d['data']['personId']"), 2)"
check "管理员没填关联人提交的账单仍走审核" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"66.00\"}" | jget "d['data']['status']")" "PENDING"

echo "=== 8. 成员只看自己的账单（日历、未来列表、详情、图片都只限自己名下的） ==="
IMG_O=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
OID=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"王五$SUF\",\"channelId\":$HUA,\"amount\":\"77.00\",\"occurAt\":\"2026-12-05 09:00:00\",\"repayAt\":\"2026-12-25 09:00:00\",\"imagePath\":\"$IMG_O\"}" | jget "d['data']['id']")
check "管理员的12月日历有别人名下的账单" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print({$MPID,$OID} <= ids)")" "True"
check "成员的12月日历只有自己名下的账单" "$(api GET "/api/records?month=2026-12" "$TOKEN_S" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print(ids=={$SBID,$SB2ID,$ABID})")" "True"
check "成员的未来列表没有别人的账单" "$(api GET "/api/records?future=true" "$TOKEN_S" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data'] if x['type']=='BILL'}; print(ids <= {$SBID,$SB2ID,$ABID})")" "True"
ALL_A=$(api GET "/api/records?all=true" "$TOKEN_A" "" | python3 -c "import json,sys; ids={x['id'] for x in json.load(sys.stdin)['data']}; print({$MPID,$OID} <= ids)")
ALL_S=$(api GET "/api/records?all=true" "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; ids={x['id'] for x in d}; print(ids <= {$SBID,$SB2ID,$ABID} and ids != set(), all(x['repayAt'] is None and x['repayment'] is None for x in d))")
check "账目总览的全部账单：管理员全租户；成员只有自己名下的、不带还款时间和状态" "$ALL_A:$ALL_S" "True:True True"
check "成员看不到别人名下已审核账单的详情=404" "$(api GET "/api/records/$OID" "$TOKEN_S" "" | jget "d['code']")" 40400
check "成员拿不到别人名下账单的图片=404" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_S" "$BASE/api/records/$OID/image")" 404
check "管理员能看别人名下账单的图片" "$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_A" "$BASE/api/records/$OID/image")" 200
check "挂在自己账号下的账单(管理员直接添加)成员能看" "$(api GET "/api/records/$ABID" "$TOKEN_S" "" | jget "d['code']")" 0

echo "=== 9. 少量必留的校验 ==="
check "非法金额(3位小数/0/负数)都被拒" "$(for a in 123.456 0.00 -5.00; do api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"$a\"}" | jget "d['code']"; done | tr '\n' ' ' | sed 's/ $//')" "40000 40000 40000"
# 早期 App 记待办时会带 amount=0，不能被金额下限拦住
check "待办带amount=0可保存" "$(api POST /api/records "$TOKEN_S" '{"type":"TODO","title":"旧版App待办","amount":"0","occurAt":"2027-03-01 09:00:00"}' | jget "d['code']")" 0
check "成员查待审核=403" "$(api GET "/api/records?pending=true" "$TOKEN_S" "" | jget "d['code']")" 40301

echo "=== 10. 角色管理 + 最后管理员保护 ==="
NEWBIE=$(api POST /api/members "$TOKEN_A" "{\"username\":\"newbie$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"新人\",\"role\":\"MEMBER\"}" | jget "d['data']['id']")
check "提升成员为管理员" "$(api PUT "/api/members/$NEWBIE/role" "$TOKEN_A" '{"role":"ADMIN"}' | jget "d['data']['role']")" "ADMIN"
# 独立租户验证最后管理员保护
RT=$(api POST /api/auth/register "" "{\"username\":\"solo$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"独苗\",\"mode\":\"CREATE\",\"tenantName\":\"独苗租户\"}")
SOLO_ID=$(echo "$RT" | jget "d['data']['member']['id']")
SOLO_TOK=$(echo "$RT" | jget "d['data']['accessToken']")
check "唯一管理员降级被拒" "$(api PUT "/api/members/$SOLO_ID/role" "$SOLO_TOK" '{"role":"MEMBER"}' | jget "d['code']")" 40000
check "关联其它租户的账号=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$SOLO_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\"}" | jget "d['code']")" 40000

echo "=== 11. 账目详情页：管理员修改已审核账单（PUT /api/records/{id}） ==="
check "成员修改账单=403" "$(api PUT "/api/records/$ABID" "$TOKEN_S" '{"settlement":"SETTLED"}' | jget "d['code']")" 40301
check "跨租户修改=404" "$(api PUT "/api/records/$ABID" "$SOLO_TOK" '{"settlement":"SETTLED"}' | jget "d['code']")" 40400
UB=$(api PUT "/api/records/$ABID" "$TOKEN_A" "{\"settlement\":\"SETTLED\",\"repayAt\":\"2026-12-25 10:00:00\",\"amount\":\"29999.50\",\"channelId\":$XYK}")
check "修改账单：结算/还款时间/金额/渠道生效，没传的转账时间不变" "$(echo "$UB" | jget "(d['data']['settlement'], d['data']['repayAt'], str(d['data']['amount']), d['data']['channelName'], d['data']['occurAt'])")" "('SETTLED', '2026-12-25 10:00:00', '29999.50', '信用卡', '2026-12-01 09:00:00')"
check "被驳回的账单不可修改=400" "$(api PUT "/api/records/$SB3ID" "$TOKEN_A" '{"settlement":"SETTLED"}' | jget "d['code']")" 40000
check "添加时材料不存在=400" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"relatedMemberId\":$STAFF_ID,\"channelId\":$HUA,\"amount\":\"1.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\",\"imagePath\":\"209901/not-exist.png\"}" | jget "d['code']")" 40000
check "移除材料" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"removeImage":true}' | jget "d['data']['imagePath']")" "None"
# 旧版 App 的两条路：老的结算接口、新的修改接口只传结算。那时「已结」就是钱还了，所以两个状态一起改
api PUT "/api/records/$ABID/settlement" "$TOKEN_A" '{"settled":false}' >/dev/null
check "旧结算接口：结算和还款一起改" "$(api GET "/api/records/$ABID" "$TOKEN_A" "" | jget "(d['data']['settlement'], d['data']['repayment'])")" "('UNSETTLED', 'UNPAID')"
# 结算（转账日条目）和还款（还款日条目）是两个独立的状态：新版 App 两个都带上，各改各的
NR=$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"settlement":"SETTLED","repayment":"UNPAID"}')
check "只改结算：还款状态不动" "$(echo "$NR" | jget "(d['data']['settlement'], d['data']['repayment'])")" "('SETTLED', 'UNPAID')"
NR2=$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"repayment":"REPAID"}')
check "只改还款：结算状态不动" "$(echo "$NR2" | jget "(d['data']['settlement'], d['data']['repayment'])")" "('SETTLED', 'REPAID')"
check "新接口只传结算(旧版App)：还款跟着改" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"settlement":"UNSETTLED"}' | jget "(d['data']['settlement'], d['data']['repayment'])")" "('UNSETTLED', 'UNPAID')"
PBID=$(api POST /api/records "$TOKEN_A2" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"5.00\"}" | jget "d['data']['id']")
check "提交人自己看得到待审核的账单" "$(api GET "/api/records/$PBID" "$TOKEN_A2" "" | jget "d['code']")" 0
# 还款提醒时间：审批时能单独设；清除必须显式置空（updateById 会跳过 null）
SB4ID=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"15.00\"}" | jget "d['data']['id']")
check "审批时设置还款提醒时间" "$(api POST "/api/records/$SB4ID/approve" "$TOKEN_A" "{\"repayAt\":\"2027-03-10 12:00:00\",\"channelId\":$HUA,\"repayRemindAt\":\"2027-03-09 09:00:00\"}" | jget "d['data']['repayRemindAt']")" "2027-03-09 09:00:00"
check "成员 me 返回自己的 personId（总览只看自己的账）" "$(api GET /api/auth/me "$TOKEN_S" "" | jget "d['data']['personId']")" "$(echo "$AP" | jget "d['data']['personId']")"
check "修改：设置还款提醒时间" "$(api PUT "/api/records/$ABID" "$TOKEN_A" '{"repayRemindAt":"2027-02-01 09:00:00"}' | jget "d['data']['repayRemindAt']")" "2027-02-01 09:00:00"
api PUT "/api/records/$ABID" "$TOKEN_A" '{"clearRepayRemind":true}' >/dev/null
check "关闭还款提醒已落库" "$(api GET "/api/records/$ABID" "$TOKEN_A" "" | jget "d['data']['repayRemindAt']")" "None"

echo "=== 12. 资料 / 改密 ==="
# 重新登录拿全新令牌（贴近真实场景）
TOKEN_S=$(api POST /api/auth/login "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['data']['accessToken']")
check "改昵称" "$(api PUT /api/auth/profile "$TOKEN_S" '{"displayName":"小张改"}' | jget "d['data']['displayName']")" "小张改"
check "改昵称后账目人物跟随" "$(api GET "/api/records/$SB2ID" "$TOKEN_S" "" | jget "d['data']['personName']")" "小张改"
check "改密成功" "$(api PUT /api/auth/password "$TOKEN_S" '{"oldPassword":"ONEpw12345678","newPassword":"NEWpw12345678"}' | jget "d['code']")" 0
LOGIN_RAW=$(api POST /api/auth/login "" "{\"username\":\"staff$SUF\",\"password\":\"NEWpw12345678\"}")
check "新密码登录成功" "$(echo "$LOGIN_RAW" | jget "d['code']")" 0
TOKEN_S=$(echo "$LOGIN_RAW" | jget "d['data']['accessToken']")

echo "=== 13. 聊天 ==="
CS=$(api POST /api/chat/conversations "$TOKEN_S" "{\"peerChatId\":\"$CHAT_A\"}")
CONV=$(echo "$CS" | jget "d['data']['id']")
check "成员按chatId建会话" "$(echo "$CS" | jget "d['code']")" 0
# 长连接推送：管理员开着一条连接，成员发消息，通知要顺着连接推下来（系统通知靠的就是它）
curl -s -N -m 8 -H "Authorization: Bearer $TOKEN_A" "$BASE/api/push/stream" > "$TMP.sse" 2>/dev/null &
SSE_PID=$!
# 连上后服务端会发一行「connected」注释；等它到（最多 3 秒）
for i in 1 2 3 4 5 6; do [ -s "$TMP.sse" ] && break; sleep 0.5; done
check "长连接建立" "$(head -c 40 "$TMP.sse" | tr -d '\n')" ":connected"
api POST /api/chat/messages "$TOKEN_S" "{\"conversationId\":$CONV,\"content\":\"这周转你5000，查收\"}" >/dev/null
sleep 1
# 「me」没有内容时服务端不带它（App 那边它是布尔，带了 "me":null 过去整条通知解析失败、被丢掉）
check "聊天通知顺着长连接推到对方（App 能解析）" "$(grep -c "event:notice" "$TMP.sse"):$(grep -c "给你发了一条消息" "$TMP.sse"):$(grep -c "\"conversationId\":\"$CONV\"" "$TMP.sse"):$(grep -c "\"me\":null" "$TMP.sse")" "1:1:1:0"
kill $SSE_PID 2>/dev/null; wait $SSE_PID 2>/dev/null
# 内置推送的开关（我 → 通知与推送）：默认关着；开着时服务器对这个账号只走长连接、不走阿里云（见 PushRouter）
PS_ON=$(api PUT /api/auth/push-sse "$TOKEN_A" '{"sse":true}')
check "打开内置推送" "$(echo "$PS_ON" | jget "d['code']"):$(echo "$PS_ON" | jget "d['data']['pushSse']"):$(api GET /api/auth/me "$TOKEN_A" "" | jget "d['data']['pushSse']")" "0:True:True"
check "关掉内置推送" "$(api PUT /api/auth/push-sse "$TOKEN_A" '{"sse":false}' | jget "d['data']['pushSse']")" "False"
check "管理员拉到消息，内容正确" "$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A" "" | jget "d['data'][0]['content']")" "这周转你5000，查收"
check "非参与者查看=404" "$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A2" "" | jget "d['code']")" 40400

echo "=== 14. 会话已读 / 待办编辑·完成·重复 / 当前未还 / 保留期预估 ==="
# --- 会话已读：未读数 = 对方发来、在我已读位置之后的消息 ---
conv_unread() { api GET /api/chat/conversations "$1" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print([x['unread'] for x in d if x['id']==$CONV])"; }
LAST_ID=$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A" "" | jget "d['data'][-1]['id']")
check "对方发来未读=1" "$(conv_unread "$TOKEN_A")" "[1]"
check "自己发的不算未读" "$(conv_unread "$TOKEN_S")" "[0]"
check "非参与者不能标记已读=404" "$(api PUT "/api/chat/conversations/$CONV/read" "$TOKEN_A2" "{\"messageId\":$LAST_ID}" | jget "d['code']")" 40400
api PUT "/api/chat/conversations/$CONV/read" "$TOKEN_A" "{\"messageId\":$LAST_ID}" >/dev/null
check "标记已读后未读=0" "$(conv_unread "$TOKEN_A")" "[0]"
# --- 图片消息 + 引用：图片只能是传上来的文件，引用只能引用同一个会话里的消息；图片只有会话双方能取 ---
FIRST_ID=$(api GET "/api/chat/messages?conversationId=$CONV&sinceId=0" "$TOKEN_A" "" | jget "d['data'][0]['id']")
IMG_C=$(up "$TOKEN_S" "$TMP.png" image/png | jget "d['data']['path']")
IMSG=$(api POST /api/chat/messages "$TOKEN_S" "{\"conversationId\":$CONV,\"type\":\"IMAGE\",\"imagePath\":\"$IMG_C\",\"imageW\":1,\"imageH\":1,\"quoteId\":$FIRST_ID}")
IMSG_ID=$(echo "$IMSG" | jget "d['data']['id']")
check "发图片消息（带引用）" "$(echo "$IMSG" | jget "(d['code'], d['data']['type'], d['data']['quoteText'])")" "(0, 'IMAGE', '这周转你5000，查收')"
check "图片不存在的路径=400" "$(api POST /api/chat/messages "$TOKEN_S" "{\"conversationId\":$CONV,\"type\":\"IMAGE\",\"imagePath\":\"209901/no.png\"}" | jget "d['code']")" 40000
img_code() { curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $1" "$BASE/api/chat/messages/$IMSG_ID/image"; }
check "图片：会话方能取 200，非参与者 404" "$(img_code "$TOKEN_A"):$(img_code "$TOKEN_A2")" "200:404"
# --- 语音消息：文件同样只能是传上来的，时长 1–60 秒；只有会话双方能取 ---
printf '\x00\x00\x00\x18ftypM4A \x00\x00\x00\x00M4A mp42isom' > "$TMP.m4a"
SND=$(up "$TOKEN_S" "$TMP.m4a" audio/mp4 | jget "d['data']['path']")
VMSG=$(api POST /api/chat/messages "$TOKEN_S" "{\"conversationId\":$CONV,\"type\":\"VOICE\",\"imagePath\":\"$SND\",\"audioSec\":3}")
VMSG_ID=$(echo "$VMSG" | jget "d['data']['id']")
check "发语音消息" "$(echo "$VMSG" | jget "(d['code'], d['data']['type'], d['data']['audioSec'])")" "(0, 'VOICE', 3)"
check "语音时长不对=400" "$(api POST /api/chat/messages "$TOKEN_S" "{\"conversationId\":$CONV,\"type\":\"VOICE\",\"imagePath\":\"$SND\",\"audioSec\":999}" | jget "d['code']")" 40000
voice_code() { curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $1" "$BASE/api/chat/messages/$VMSG_ID/audio"; }
check "语音：会话方能取 200，非参与者 404" "$(voice_code "$TOKEN_A"):$(voice_code "$TOKEN_A2")" "200:404"
check "会话列表最后一条的预览是「[语音]」" "$(api GET /api/chat/conversations "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print([x['lastMessage'] for x in d if x['id']==$CONV])")" "['[语音]']"

# --- 待办：编辑 / 完成 / 重复 ---
check "别人不能改待办(管理员也不行)=403" "$(api PUT "/api/records/$TDID/todo" "$TOKEN_A" '{"title":"x"}' | jget "d['code']")" 40301
check "改待办名称" "$(api PUT "/api/records/$TDID/todo" "$TOKEN_S" '{"title":"催张三结账(改)"}' | jget "d['data']['title']")" "催张三结账(改)"
check "标记完成" "$(api PUT "/api/records/$TDID/done" "$TOKEN_S" '{"date":"2027-02-10","done":true}' | jget "d['data']['doneDates']")" "['2027-02-10']"
check "取消完成" "$(api PUT "/api/records/$TDID/done" "$TOKEN_S" '{"date":"2027-02-10","done":false}' | jget "d['data']['doneDates']")" "[]"
# 重复待办：1 月开始、每月重复 → 3 月的月视图也要返回它；不重复的待办不会跨月
RT=$(api POST /api/records "$TOKEN_S" '{"type":"TODO","title":"交房租","occurAt":"2027-01-15 09:00:00","repeat":"MONTHLY"}')
RTID=$(echo "$RT" | jget "d['data']['id']")
check "建重复待办(重复规则已存)" "$(echo "$RT" | jget "(d['code'], d['data']['repeat'])")" "(0, 'MONTHLY')"
check "重复待办跨月返回(3月)" "$(api GET "/api/records?month=2027-03" "$TOKEN_S" "" | python3 -c "import json,sys; print(any(x['id']==$RTID for x in json.load(sys.stdin)['data']))")" "True"
check "不重复的待办不跨月(3月)" "$(api GET "/api/records?month=2027-03" "$TOKEN_S" "" | python3 -c "import json,sys; print(not any(x['id']==$TDID for x in json.load(sys.stdin)['data']))")" "True"
# 从过去开始、每天重复：提醒指针落到下一个还没到的时刻，且仍在未来列表里
PT=$(api POST /api/records "$TOKEN_S" '{"type":"TODO","title":"每天记账","occurAt":"2026-11-01 09:00:00","repeat":"DAILY"}')
PTID=$(echo "$PT" | jget "d['data']['id']")
check "过去开始的重复待办：提醒指针在未来" "$(echo "$PT" | jget "d['data']['remindAt'] > __import__('datetime').datetime.now().strftime('%Y-%m-%d %H:%M:%S')")" "True"
check "过去开始的重复待办仍在未来列表" "$(api GET "/api/records?future=true" "$TOKEN_S" "" | python3 -c "import json,sys; print(any(x['id']==$PTID for x in json.load(sys.stdin)['data']))")" "True"
check "重复待办按次完成" "$(api PUT "/api/records/$RTID/done" "$TOKEN_S" '{"date":"2027-01-15","done":true}' | jget "d['data']['doneDates']")" "['2027-01-15']"
check "改成不重复" "$(api PUT "/api/records/$RTID/todo" "$TOKEN_S" '{"repeat":"NONE"}' | jget "d['data']['repeat']")" "NONE"

# --- 当前未还：已审核 + 未还款，不分月份；成员只看自己名下的 ---
OWN_BEFORE=$(api GET /api/records/outstanding "$TOKEN_S" "")
check "成员的当前未还只汇总自己" "$(echo "$OWN_BEFORE" | jlen)" "1"
CNT_BEFORE=$(echo "$OWN_BEFORE" | jget "d['data'][0]['count']")
check "未还笔数 ≥ 2(两笔审批通过的小张账单)" "$(python3 -c "print($CNT_BEFORE >= 2)")" "True"
# 只改结算（新版 App 的改法）：还款状态不动，这笔账仍在「当前未还」里
api PUT "/api/records/$SB2ID" "$TOKEN_A" '{"settlement":"SETTLED","repayment":"UNPAID"}' >/dev/null
check "只改结算不影响当前未还" "$(api GET /api/records/outstanding "$TOKEN_S" "" | jget "d['data'][0]['count']")" "$CNT_BEFORE"
# 标记已还款：从「当前未还」里消失
api PUT "/api/records/$SB2ID" "$TOKEN_A" '{"repayment":"REPAID"}' >/dev/null
check "标记已还款后未还笔数减 1" "$(api GET /api/records/outstanding "$TOKEN_S" "" | jget "d['data'][0]['count']")" "$((CNT_BEFORE-1))"
api PUT "/api/records/$SB2ID" "$TOKEN_A" '{"settlement":"UNSETTLED","repayment":"UNPAID"}' >/dev/null
check "管理员的当前未还含手写人物" "$(api GET /api/records/outstanding "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print(any(x['personName']=='李四改$SUF' for x in d))")" "True"
check "未还款的账单明细笔数 = 未还汇总笔数" "$(api GET /api/records/unpaid "$TOKEN_S" "" | jlen)" "$CNT_BEFORE"
check "成员端看不到结算和还款状态" "$(api GET "/api/records/$SB2ID" "$TOKEN_S" "" | jget "(d['data']['settlement'], d['data']['repayment'])")" "(None, None)"

# --- 保留期：受影响笔数和定时清理是同一个判定 ---
A12=$(api GET /api/retention "$TOKEN_A" "" | jget "d['data']['affected']['12']")
OLD_S=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"老账$SUF\",\"channelId\":$HUA,\"amount\":\"10.00\",\"occurAt\":\"2020-01-01 09:00:00\",\"repayAt\":\"2020-02-01 09:00:00\"}" | jget "d['data']['id']")
api PUT "/api/records/$OLD_S" "$TOKEN_A" '{"settlement":"SETTLED"}' >/dev/null
api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"老账$SUF\",\"channelId\":$HUA,\"amount\":\"11.00\",\"occurAt\":\"2020-01-01 09:00:00\",\"repayAt\":\"2020-02-01 09:00:00\"}" >/dev/null
# 待审核、但转账日期很早：补录来审核的账，不该没审就被算作过期
api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"12.00\",\"occurAt\":\"2020-01-01 09:00:00\"}" >/dev/null
B12=$(api GET /api/retention "$TOKEN_A" "" | jget "d['data']['affected']['12']")
check "结算和还款都完成的老账计入过期(其他不计)" "$B12" "$((A12+1))"
# 已结算但没还款 / 已还款但没结算：只要有一个没完成就不能清理
OS1=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"老账$SUF\",\"channelId\":$HUA,\"amount\":\"13.00\",\"occurAt\":\"2020-01-01 09:00:00\",\"repayAt\":\"2020-02-01 09:00:00\"}" | jget "d['data']['id']")
api PUT "/api/records/$OS1" "$TOKEN_A" '{"settlement":"SETTLED","repayment":"UNPAID"}' >/dev/null
OS2=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"老账$SUF\",\"channelId\":$HUA,\"amount\":\"14.00\",\"occurAt\":\"2020-01-01 09:00:00\",\"repayAt\":\"2020-02-01 09:00:00\"}" | jget "d['data']['id']")
api PUT "/api/records/$OS2" "$TOKEN_A" '{"repayment":"REPAID"}' >/dev/null
check "已结算未还款、已还款未结算的老账都不清理" "$(api GET /api/retention "$TOKEN_A" "" | jget "d['data']['affected']['12']")" "$B12"
check "改保留期后返回受影响笔数" "$(api PUT /api/retention "$TOKEN_A" '{"months":6}' | python3 -c "import json,sys; print(sorted(json.load(sys.stdin)['data']['affected'], key=int)==['1','3','6','12'])")" "True"

echo
echo "=== 15. 关联人预选名单 ==="
check "关联人预选：列出人物且成员不能访问" "$(api GET /api/persons "$TOKEN_A" "" | jget "(d['code'], len(d['data']) >= 2)"):$(api GET /api/persons "$TOKEN_S" "" | jget "d['code']")" "(0, True):40301"

echo "=== 16. 视图（接口字段还叫 simpleView：true = 报销视图）：新账号默认报销视图，管理员给人打开账目视图 ==="
# 在独苗租户里验证，不动前面的数据
SOLO_IN=$(api POST /api/auth/login "" "{\"username\":\"solo$SUF\",\"password\":\"ONEpw12345678\"}")
JOIN_SOLO=$(echo "$SOLO_IN" | jget "d['data']['member']['joinCode']")
RP=$(api POST /api/auth/register "" "{\"username\":\"plain$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"报销用户\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN_SOLO\"}")
TOKEN_P=$(echo "$RP" | jget "d['data']['accessToken']")
PLAIN_ID=$(echo "$RP" | jget "d['data']['member']['id']")
HUA2=$(api GET /api/channels "$SOLO_TOK" "" | python3 -c "import json,sys; print(json.load(sys.stdin)['data'][0]['id'])")
SVTD=$(api POST /api/records "$TOKEN_P" '{"type":"TODO","title":"报销视图里的待办","occurAt":"2026-12-01 09:00:00"}')
SVTD_ID=$(echo "$SVTD" | jget "d['data']['id']")
SVE=$(api POST /api/records "$TOKEN_P" '{"type":"EXPENSE","title":"打车","amount":"88.50","occurAt":"2026-12-10 09:00:00"}')
SVE_ID=$(echo "$SVE" | jget "d['data']['id']")
CODES="$(api POST /api/records "$TOKEN_P" "{\"type\":\"BILL\",\"channelId\":$HUA2,\"amount\":\"1.00\"}" | jget "d['code']")"
CODES="$CODES $(api GET "/api/records?mine=true" "$TOKEN_P" "" | jget "d['code']")"
CODES="$CODES $(api GET /api/records/outstanding "$TOKEN_P" "" | jget "d['code']")"
CODES="$CODES $(api GET "/api/records?all=true" "$TOKEN_P" "" | jget "d['code']")"
CODES="$CODES $(api GET /api/channels "$TOKEN_P" "" | jget "d['code']")"
CODES="$CODES $(echo "$SVE" | jget "d['code']")"
CODES="$CODES $(echo "$SVTD" | jget "d['code']")"
CODES="$CODES $(api GET "/api/records?expenses=true" "$TOKEN_P" "" | jget "d['code']")"
check "新成员默认是报销视图：记账 / 未还 / 账目总览 / 渠道拒绝；我的提交、报销、待办、报销总览照常" "$(echo "$RP" | jget "d['data']['member']['simpleView']"):$CODES" "True:40301 0 40301 40301 40301 0 0 0"
check "报销单提交后待审核、不进日历；日历里看不到账单，只有待办" "$(echo "$SVE" | jget "(d['data']['type'], d['data']['status'])"):$(api GET "/api/records?month=2026-12" "$TOKEN_P" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print((sum(1 for x in d if x['type']!='TODO'), any(x['id']==$SVTD_ID for x in d)))")" "('EXPENSE', 'PENDING'):(0, True)"
# 管理员给 TA 打开账目视图：能提交账单了，已通过的账单进自己的日历
SVON=$(api PUT "/api/members/$PLAIN_ID/simple-view" "$SOLO_TOK" '{"simpleView":false}')
PBID=$(api POST /api/records "$TOKEN_P" "{\"type\":\"BILL\",\"channelId\":$HUA2,\"amount\":\"66.00\",\"occurAt\":\"2026-12-05 10:00:00\"}" | jget "d['data']['id']")
api POST "/api/records/$PBID/approve" "$SOLO_TOK" "{\"repayAt\":\"2026-12-25 10:00:00\",\"channelId\":$HUA2}" >/dev/null
PB2ID=$(api POST /api/records "$TOKEN_P" "{\"type\":\"BILL\",\"channelId\":$HUA2,\"amount\":\"77.00\",\"occurAt\":\"2026-12-06 10:00:00\"}" | jget "d['data']['id']")
OPENED="$(echo "$SVON" | jget "(d['code'], d['data']['simpleView'])"):$(api GET /api/auth/me "$TOKEN_P" "" | jget "d['data']['simpleView']"):$(api GET "/api/records?month=2026-12" "$TOKEN_P" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print(sorted(x['type'] for x in d))")"
check "管理员给成员打开账目视图：能提交账单了，已通过的账单进自己的日历" "$OPENED" "(0, False):False:['BILL', 'TODO']"
# 新建的管理员带着「报销视图」这个标记（新账号的默认值），照样两种视图都有：账单能看能审；给管理员设置视图会被拒
CA2=$(api POST /api/members "$SOLO_TOK" "{\"username\":\"svadmin$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"报销管理员\",\"role\":\"ADMIN\"}")
SVADMIN_ID=$(echo "$CA2" | jget "d['data']['id']")
TOKEN_SA=$(api POST /api/auth/login "" "{\"username\":\"svadmin$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['data']['accessToken']")
SVDENY=$(api PUT "/api/members/$SVADMIN_ID/simple-view" "$SOLO_TOK" '{"simpleView":true}' | jget "d['code']")
check "管理员两种视图都有：待审核里账单、报销单都在，审得了账单；给管理员设置视图=400" "$(echo "$CA2" | jget "(d['data']['role'], d['data']['simpleView'])"):$(api GET "/api/records?pending=true" "$TOKEN_SA" "" | jget "[x['type'] for x in d['data']]"):$(api POST "/api/records/$PB2ID/approve" "$TOKEN_SA" "{\"repayAt\":\"2027-01-10 12:00:00\",\"channelId\":$HUA2}" | jget "d['code']"):$SVDENY" "('ADMIN', True):['BILL', 'EXPENSE']:0:40000"
AP=$(api POST "/api/records/$SVE_ID/approve" "$TOKEN_SA" '{"repayAt":null,"channelId":null}')
check "通过报销单：不用渠道和还款日，通过后待结算" "$(echo "$AP" | jget "(d['code'], d['data']['status'], d['data']['settlement'], d['data']['repayAt'], d['data']['channelName'])")" "(0, 'APPROVED', 'UNSETTLED', None, '-')"
check "通过后进本人日历和报销总览（报销总览里没有待审核的）" "$(api GET "/api/records?month=2026-12" "$TOKEN_P" "" | jget "[x['id'] for x in d['data'] if x['type']=='EXPENSE']"):$(api GET "/api/records?expenses=true" "$TOKEN_P" "" | jget "[x['id'] for x in d['data']]")" "[$SVE_ID]:[$SVE_ID]"
check "报销单结算：成员改不了，管理员能标记已结" "$(api PUT "/api/records/$SVE_ID" "$TOKEN_P" '{"settlement":"SETTLED"}' | jget "d['code']"):$(api PUT "/api/records/$SVE_ID" "$SOLO_TOK" '{"settlement":"SETTLED"}' | jget "(d['code'], d['data']['settlement'], d['data']['repayment'])")" "40301:(0, 'SETTLED', None)"
check "成员改不了别人的视图" "$(api PUT "/api/members/$PLAIN_ID/simple-view" "$TOKEN_P" '{"simpleView":true}' | jget "d['code']")" 40301
# 再关掉：回到报销视图，刚才能看到的那笔账单看不到了，报销和待办还在。
# 关掉的同时对方的长连接上要收到「我是谁变了」的信号（TA 的 App 马上换视图）；登录态不动，不用重新登录
curl -s -N -m 6 -H "Authorization: Bearer $TOKEN_P" "$BASE/api/push/stream" > "$TMP.ssep" 2>/dev/null &
for i in 1 2 3 4 5 6; do [ -s "$TMP.ssep" ] && break; sleep 0.5; done
api PUT "/api/members/$PLAIN_ID/simple-view" "$SOLO_TOK" '{"simpleView":true}' >/dev/null
sleep 1
check "改了视图：对方的长连接马上收到「我是谁变了」的信号" "$(grep -c "\"me\":true" "$TMP.ssep")" 1
OFF="$(api POST /api/records "$TOKEN_P" "{\"type\":\"BILL\",\"channelId\":$HUA2,\"amount\":\"2.00\"}" | jget "d['code']"):$(api GET "/api/records?month=2026-12" "$TOKEN_P" "" | jget "[x['type'] for x in d['data']]"):$(api GET "/api/records?expenses=true" "$TOKEN_P" "" | jlen):$(api GET /api/auth/me "$TOKEN_P" "" | jget "d['code']")"
check "管理员关掉账目视图：提交账单=403，日历里账单没了，报销和待办还在，登录态还在" "$OFF" "40301:['TODO', 'EXPENSE']:1:0"

echo "=== 17. 收款方：记在账单上、名单最近用过的在前、删名单不动账单；关联人名单可删 ==="
# 都在 A 租户里，用前面已经建好的手写人物和一个账号人物
read -r PID_WANG PNAME_WANG <<< "$(api GET /api/persons "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; p=next(x for x in d if x['memberId'] is None); print(p['id'], p['name'])")"
PID_ACC=$(api GET /api/persons "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print(next(x['id'] for x in d if x['memberId'] is not None))")
PV1=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"$PNAME_WANG\",\"channelId\":$HUA,\"amount\":\"21.00\",\"occurAt\":\"2026-12-06 09:00:00\",\"repayAt\":\"2026-12-26 09:00:00\",\"payee\":\"房东$SUF\"}" | jget "d['data']['id']")
api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"$PNAME_WANG\",\"channelId\":$HUA,\"amount\":\"22.00\",\"occurAt\":\"2026-12-06 09:00:00\",\"repayAt\":\"2026-12-26 09:00:00\",\"payee\":\"物业$SUF\"}" >/dev/null
check "账单记着收款方；名单最近用过的在前" "$(api GET "/api/records/$PV1" "$TOKEN_A" "" | jget "d['data']['payee']"):$(api GET /api/payees "$TOKEN_A" "" | python3 -c "import json,sys; print([x['name'] for x in json.load(sys.stdin)['data']])")" "房东$SUF:['物业$SUF', '房东$SUF']"
PYID=$(api GET /api/payees "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print(next(x['id'] for x in d if x['name']=='房东$SUF'))")
api DELETE "/api/payees/$PYID" "$TOKEN_A" "" >/dev/null
api PUT "/api/records/$PV1" "$TOKEN_A" "{\"payee\":\"房东$SUF\"}" >/dev/null
check "删名单不动账单；再用一次又回到名单最上面" "$(api GET "/api/records/$PV1" "$TOKEN_A" "" | jget "d['data']['payee']"):$(api GET /api/payees "$TOKEN_A" "" | python3 -c "import json,sys; print([x['name'] for x in json.load(sys.stdin)['data']])")" "房东$SUF:['房东$SUF', '物业$SUF']"
api PUT "/api/records/$PV1" "$TOKEN_A" '{"payee":""}' >/dev/null
check "传空串清掉收款方" "$(api GET "/api/records/$PV1" "$TOKEN_A" "" | jget "d['data']['payee']")" "None"
listed() { api GET /api/persons "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin)['data']; print(any(x['id']==$PID_WANG for x in d))"; }
BEFORE=$(listed)
D1=$(api DELETE "/api/persons/$PID_WANG" "$TOKEN_A" "" | jget "d['code']")
AFTER=$(listed)
D2=$(api DELETE "/api/persons/$PID_ACC" "$TOKEN_A" "" | jget "d['code']")
api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personName\":\"$PNAME_WANG\",\"channelId\":$HUA,\"amount\":\"23.00\",\"occurAt\":\"2026-12-06 09:00:00\",\"repayAt\":\"2026-12-26 09:00:00\"}" >/dev/null
check "关联人名单：手写的能删、账号的不能删、删了再记又回来" "$BEFORE:$D1:$AFTER:$D2:$(listed)" "True:0:False:40000:True"

echo "=== 18. 用户 ID 保护名单：名单里的人只能被名单里的人主动发起会话；名单外的人来加，看到的和「不存在」一样 ==="
# 单起一个租户，不动前面的数据：一个管理员、一个名单外的、一个名单里的
GB=$(api POST /api/auth/register "" "{\"username\":\"guard$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"名单管理员\",\"mode\":\"CREATE\",\"tenantName\":\"保护测试$SUF\"}")
TOKEN_G=$(echo "$GB" | jget "d['data']['accessToken']")
CHAT_G=$(echo "$GB" | jget "d['data']['member']['chatId']")
GUARD_ID=$(echo "$GB" | jget "d['data']['member']['id']")
JOIN_G=$(echo "$GB" | jget "d['data']['member']['joinCode']")
OB=$(api POST /api/auth/register "" "{\"username\":\"out$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"名单外\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN_G\"}")
TOKEN_OUT=$(echo "$OB" | jget "d['data']['accessToken']")
IB=$(api POST /api/auth/register "" "{\"username\":\"in$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"名单里\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN_G\"}")
TOKEN_IN=$(echo "$IB" | jget "d['data']['accessToken']")
CHAT_IN=$(echo "$IB" | jget "d['data']['member']['chatId']")
# 进名单之前建的会话
CONV_OG=$(api POST /api/chat/conversations "$TOKEN_OUT" "{\"peerChatId\":\"$CHAT_G\"}" | jget "d['data']['id']")
PG=$(api POST /api/members/id-protection "$TOKEN_G" "{\"chatId\":\"$CHAT_G\"}")
check "管理员把用户 ID 加进保护名单" "$(echo "$PG" | jget "(d['code'], d['data']['chatId'])")" "(0, '$CHAT_G')"
BLOCKED=$(api POST /api/chat/conversations "$TOKEN_OUT" "{\"peerChatId\":\"$CHAT_G\"}" | jget "(d['code'], d['message'])")
MISSING=$(api POST /api/chat/conversations "$TOKEN_OUT" '{"peerChatId":"ZZZZZZ9"}' | jget "(d['code'], d['message'])")
check "名单外的人加名单里的人：回答和不存在的 ID 一模一样" "$BLOCKED" "$MISSING"
PI=$(api POST /api/members/id-protection "$TOKEN_G" "{\"chatId\":\"$CHAT_IN\"}")
check "名单里的人互相能建会话；名单外的加另一个名单里的也是 404" "$(echo "$PI" | jget "d['code']"):$(api POST /api/chat/conversations "$TOKEN_IN" "{\"peerChatId\":\"$CHAT_G\"}" | jget "d['code']"):$(api POST /api/chat/conversations "$TOKEN_OUT" "{\"peerChatId\":\"$CHAT_IN\"}" | jget "d['code']")" "0:0:40400"
check "进名单之前建的会话照常能发消息" "$(api POST /api/chat/messages "$TOKEN_OUT" "{\"conversationId\":$CONV_OG,\"content\":\"名单之前就有会话\"}" | jget "d['code']")" "0"
check "普通用户看不到、也改不了名单" "$(api GET /api/members/id-protection "$TOKEN_OUT" "" | jget "d['code']"):$(api POST /api/members/id-protection "$TOKEN_OUT" "{\"chatId\":\"$CHAT_IN\"}" | jget "d['code']")" "40301:40301"
check "别的团队的 ID、格式不对的、已经在名单里的都加不进去" "$(api POST /api/members/id-protection "$TOKEN_G" "{\"chatId\":\"$CHAT_A\"}" | jget "d['code']"):$(api POST /api/members/id-protection "$TOKEN_G" '{"chatId":"ab"}' | jget "d['code']"):$(api POST /api/members/id-protection "$TOKEN_G" "{\"chatId\":\"$CHAT_G\"}" | jget "d['code']")" "40400:40000:40000"
check "名单按用户 ID 排着列出来" "$(api GET /api/members/id-protection "$TOKEN_G" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(d['code'], sorted(x['chatId'] for x in d['data']))")" "0 $(python3 -c "print(sorted(['$CHAT_G', '$CHAT_IN']))")"
DI=$(api DELETE "/api/members/id-protection/$CHAT_IN" "$TOKEN_G" "" | jget "d['code']")
check "移出名单后：他又加不了名单里的人，名单里也只剩一个" "$DI:$(api POST /api/chat/conversations "$TOKEN_IN" "{\"peerChatId\":\"$CHAT_G\"}" | jget "d['code']"):$(api GET /api/members/id-protection "$TOKEN_G" "" | jget "[x['chatId'] for x in d['data']]")" "0:40400:['$CHAT_G']"

echo "=== 19. 一笔账多张材料（第一张一直在 imagePath 里，旧版 App 只认它） ==="
IMA=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
IMB=$(up "$TOKEN_A" "$TMP.png" image/png | jget "d['data']['path']")
MBODY="{\"type\":\"BILL\",\"personName\":\"多图$SUF\",\"channelId\":$HUA,\"amount\":\"5.00\",\"occurAt\":\"2026-12-01 09:00:00\",\"repayAt\":\"2026-12-21 09:00:00\""
MB=$(api POST /api/records "$TOKEN_A" "$MBODY,\"imagePaths\":[\"$IMA\",\"$IMB\"]}")
MBID=$(echo "$MB" | jget "d['data']['id']")
check "存多张材料：全部返回，第一张也在 imagePath 里" "$(echo "$MB" | jget "(d['data']['imagePaths'], d['data']['imagePath'] == '$IMA')")" "(['$IMA', '$IMB'], True)"
CODE2=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_A" "$BASE/api/records/$MBID/image/1")
CODE3=$(curl -s -o /dev/null -w '%{http_code}' -H "Authorization: Bearer $TOKEN_A" "$BASE/api/records/$MBID/image/2")
check "第二张材料取得到，没有第三张=404" "$CODE2:$CODE3" "200:404"
ONE=$(api PUT "/api/records/$MBID" "$TOKEN_A" "{\"imagePaths\":[\"$IMB\"]}" | jget "(d['data']['imagePaths'], d['data']['imagePath'] == '$IMB')")
NONE=$(api PUT "/api/records/$MBID" "$TOKEN_A" '{"removeImage":true}' | jget "(d['data']['imagePaths'], d['data']['imagePath'])")
check "改账单：整份清单替换成一张；旧版 App 的移除还是全删掉" "$ONE:$NONE" "(['$IMB'], True):([], None)"
TEN=$(printf '"209912/x%d.png",' 1 2 3 4 5 6 7 8 9 10 | sed 's/,$//')
check "材料超过 9 张=400" "$(api POST /api/records "$TOKEN_A" "$MBODY,\"imagePaths\":[$TEN]}" | jget "d['code']")" 40000

echo "=== 20. 使用反馈：谁都能提；成员只看得到自己提的，管理员看得到本团队全部 ==="
FBS=$(api POST /api/feedback "$TOKEN_S" '{"content":"希望日历能按周看"}')
FBID=$(echo "$FBS" | jget "d['data']['id']")
FBA=$(api POST /api/feedback "$TOKEN_A2" '{"content":"审核页想按人筛选"}')
check "提交反馈：只有空白的不收，一分钟内重复的不算" "$(api POST /api/feedback "$TOKEN_S" '{"content":"   "}' | jget "d['code']"):$(api POST /api/feedback "$TOKEN_S" '{"content":"希望日历能按周看"}' | jget "d['code']"):$(echo "$FBS" | jget "(d['code'], d['data']['memberName'], d['data']['memberRealName'])")" "40000:40000:(0, '小张改', None)"
check "成员只看得到自己提的，而且不带名称备注" "$(api GET /api/feedback "$TOKEN_S" "" | jget "([x['id'] for x in d['data']], d['data'][0]['memberRealName'])")" "([$FBID], None)"
check "管理员看得到本团队全部人提的（最新的在前）" "$(api GET /api/feedback "$TOKEN_A" "" | jget "[x['id'] for x in d['data']]")" "[$(echo "$FBA" | jget "d['data']['id']"), $FBID]"
NOAUTH=$(api POST /api/feedback "" '{"content":"x"}' | jget "d['code']")
check "没登录不能提" "$NOAUTH" 40100
# 红点：有人提了反馈，没看过的管理员那儿数字变大（自己提的不算）；看过了就消；成员恒为 0、也调不了「看过了」
FBAID=$(echo "$FBA" | jget "d['data']['id']")
UN_A=$(api GET /api/feedback/unread "$TOKEN_A" "" | jget "d['data']['count']")
UN_A2=$(api GET /api/feedback/unread "$TOKEN_A2" "" | jget "d['data']['count']")
UN_S=$(api GET /api/feedback/unread "$TOKEN_S" "" | jget "d['data']['count']")
check "红点：有人提了反馈，没看过的管理员那儿有（自己提的不算），成员恒为 0" "$UN_A:$UN_A2:$UN_S" "2:0:0"
SEEN1=$(api POST /api/feedback/seen "$TOKEN_A" "{\"maxId\":$FBAID}" | jget "d['code']")
UN_AFTER=$(api GET /api/feedback/unread "$TOKEN_A" "" | jget "d['data']['count']")
SEEN2=$(api POST /api/feedback/seen "$TOKEN_A" "{\"maxId\":$FBID}" | jget "d['code']")
UN_BACK=$(api GET /api/feedback/unread "$TOKEN_A" "" | jget "d['data']['count']")
SEEN3=$(api POST /api/feedback/seen "$TOKEN_S" '{"maxId":1}' | jget "d['code']")
check "看过了红点就消；只往前记，往回退不算；成员调不了这个接口" "$SEEN1:$UN_AFTER:$SEEN2:$UN_BACK:$SEEN3" "0:0:0:0:40301"

echo "=== 21. 备注名称（接口字段叫 realName）：只有管理员看得到 ==="
RN=$(api PUT "/api/members/$STAFF_ID/real-name" "$TOKEN_A" '{"realName":"张三"}')
RB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"channelId\":$HUA,\"amount\":\"9.00\",\"occurAt\":\"2026-12-08 10:00:00\"}")
RBID=$(echo "$RB" | jget "d['data']['id']")
check "管理员备注名称：管理员看提交看得到，提交人自己看不到" "$(echo "$RN" | jget "(d['code'], d['data']['realName'])"):$(api GET "/api/records/$RBID" "$TOKEN_A" "" | jget "d['data']['submittedByRealName']"):$(api GET "/api/records/$RBID" "$TOKEN_S" "" | jget "d['data']['submittedByRealName']"):$(api GET /api/members "$TOKEN_A" "" | jget "[x['realName'] for x in d['data'] if x['id']==$STAFF_ID]")" "(0, '张三'):"'张三'":None:['张三']"
check "空串是清掉备注" "$(api PUT "/api/members/$STAFF_ID/real-name" "$TOKEN_A" '{"realName":""}' | jget "d['data']['realName']")" "None"

echo "=== 22. 删除账号：不能删自己、成员删不了别人；删掉的登录不了，提过的反馈一起没了 ==="
# 在保护名单那个租户里：临时建一个成员，提一条反馈，再删掉
TB=$(api POST /api/auth/register "" "{\"username\":\"tmp$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"临时成员\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN_G\"}")
TMP_ID=$(echo "$TB" | jget "d['data']['member']['id']")
TOKEN_TMP=$(echo "$TB" | jget "d['data']['accessToken']")
FBT=$(api POST /api/feedback "$TOKEN_TMP" '{"content":"随便提一条"}')
# 三次删除先做掉，再让被删的账号去登录（不带令牌的登录请求写在 check 的嵌套引号里会被本机 bash 3.2 弄坏）
DELS="$(api DELETE "/api/members/$GUARD_ID" "$TOKEN_G" "" | jget "d['code']"):$(api DELETE "/api/members/$TMP_ID" "$TOKEN_OUT" "" | jget "d['code']"):$(api DELETE "/api/members/$TMP_ID" "$TOKEN_G" "" | jget "d['code']")"
TMPLOGIN=$(api POST /api/auth/login "" "{\"username\":\"tmp$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['code']")
check "删除账号的边界" "$DELS:$TMPLOGIN:$(api GET /api/feedback "$TOKEN_G"  "" | jget "[x['id'] for x in d['data']]")" "40000:40301:0:40101:[]"

echo "========== 结果: $pass 通过 / $fail 失败 =========="
rm -f "$TMP.png"
exit $fail
