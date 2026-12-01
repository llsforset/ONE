#!/usr/bin/env bash
# ONE server 冒烟测试：认证/租户隔离/权限分级/令牌旋转/限流/参数校验
#           + 账单审批流/驳回重提/TODO永久/人物可见性/截图上传安全
# 用法: ./smoke-test.sh  （默认 http://127.0.0.1:8090，可用 SERVER_URL 覆盖）
set -u
BASE=${SERVER_URL:-http://127.0.0.1:8090}
SUF=$$
TMP=/tmp/one-smoke-$$
pass=0; fail=0

check() { # 描述 实际 期望
  if [ "$2" = "$3" ]; then pass=$((pass+1)); echo "PASS: $1"
  else fail=$((fail+1)); echo "FAIL: $1 —— 实际[$2] 期望[$3]"; fi
}
jget() { python3 -c "import json,sys,decimal; d=json.load(sys.stdin, parse_float=decimal.Decimal); print($1)" 2>/dev/null; }
jlen() { python3 -c "import json,sys; print(len(json.load(sys.stdin)['data']))" 2>/dev/null; }
jhas() { python3 -c "import json,sys; print($2 in [x['id'] for x in json.load(sys.stdin)['data']])" "$1" 2>/dev/null; }
api() { # 方法 路径 token 数据
  local m=$1 p=$2 t=$3 d=$4
  if [ -n "$t" ]; then
    curl -s -X "$m" -H "Authorization: Bearer $t" -H "Content-Type: application/json" -d "$d" "$BASE$p"
  else
    curl -s -X "$m" -H "Content-Type: application/json" -d "$d" "$BASE$p"
  fi
}
up() { # token 文件路径 MIME
  curl -s -X POST -H "Authorization: Bearer $1" -F "file=@$2;type=$3" "$BASE/api/uploads"
}
PNG_B64="iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
echo "$PNG_B64" | base64 -d > "$TMP.png"
echo "not an image at all" > "$TMP.txt"
dd if=/dev/zero of="$TMP.big" bs=1048576 count=6 2>/dev/null

echo "=== 0. 健康检查 ==="
curl -sf "$BASE/actuator/health" >/dev/null && check "actuator health" 0 0 || check "actuator health" 1 0

echo "=== 1. 注册租户A管理员 ==="
R=$(api POST /api/auth/register "" "{\"username\":\"boss$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"管家A\",\"mode\":\"CREATE\",\"tenantName\":\"测试租户A\"}")
check "注册租户A" "$(echo "$R" | jget "d['code']")" 0
TOKEN_A=$(echo "$R" | jget "d['data']['accessToken']")
REF_A=$(echo "$R" | jget "d['data']['refreshToken']")
JOIN=$(echo "$R" | jget "d['data']['member']['joinCode']")
check "创建者角色=ADMIN" "$(echo "$R" | jget "d['data']['member']['role']")" "ADMIN"

echo "=== 2. 预设：默认渠道 + 共享人物 ==="
CH=$(api GET /api/channels "$TOKEN_A" "")
CH_N=$(echo "$CH" | jlen)
check "默认渠道4个" "$CH_N" "4"
CH1=$(echo "$CH" | jget "d['data'][0]['id']")
CH2=$(echo "$CH" | jget "d['data'][1]['id']")
P=$(api POST /api/persons "$TOKEN_A" "{\"name\":\"张三\"}")
check "新增共享人物张三" "$(echo "$P" | jget "d['code']")" 0
PID=$(echo "$P" | jget "d['data']['id']")
P2=$(api POST /api/persons "$TOKEN_A" "{\"name\":\"李四\"}")
PID2=$(echo "$P2" | jget "d['data']['id']")
check "新增共享人物李四" "$(echo "$P2" | jget "d['code']")" 0

echo "=== 3. 记账：过去账 + 未来账（管理员直接生效） ==="
R1=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"direction\":\"OUT\",\"amount\":\"30000.00\",\"occurAt\":\"2026-11-20 10:00:00\",\"remark\":\"房租\"}")
check "管理员记过去账" "$(echo "$R1" | jget "d['code']")" 0
check "金额两位小数" "$(echo "$R1" | jget "d['data']['amount']")" "30000.00"
RID1=$(echo "$R1" | jget "d['data']['id']")
R2=$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH2,\"direction\":\"IN\",\"amount\":\"1234.56\",\"occurAt\":\"2027-06-20 09:00:00\",\"remindAt\":\"2027-06-19 08:00:00\"}")
check "管理员记未来账(带提醒)" "$(echo "$R2" | jget "d['code']")" 0

echo "=== 4. 查询：月视图 / 未来账列表 ==="
M=$(api GET "/api/records?month=2026-11" "$TOKEN_A" "")
check "11月月视图1条" "$(echo "$M" | jlen)" "1"
F=$(api GET "/api/records?future=true" "$TOKEN_A" "")
check "未来账列表1条" "$(echo "$F" | jlen)" "1"

echo "=== 5. 保留期：默认3个月，管理员可改 ==="
check "默认保留期=3" "$(api GET /api/retention "$TOKEN_A" "" | jget "d['data']['months']")" 3
check "管理员改为6" "$(api PUT /api/retention "$TOKEN_A" "{\"months\":6}" | jget "d['code']")" 0
check "读回=6" "$(api GET /api/retention "$TOKEN_A" "" | jget "d['data']['months']")" 6
check "非法保留期被拒" "$(api PUT /api/retention "$TOKEN_A" "{\"months\":5}" | jget "d['code']")" 40000

echo "=== 6. 租户隔离（越权防护） ==="
RB=$(api POST /api/auth/register "" "{\"username\":\"boss2$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"管家B\",\"mode\":\"CREATE\",\"tenantName\":\"测试租户B\"}")
TOKEN_B=$(echo "$RB" | jget "d['data']['accessToken']")
check "B租户读A租户账目=404" "$(api GET "/api/records/$RID1" "$TOKEN_B" "" | jget "d['code']")" 40400
check "B租户删A租户人物=404" "$(api DELETE "/api/persons/$PID" "$TOKEN_B" "" | jget "d['code']")" 40400
check "A租户人物仍在预设列表中" "$(api GET /api/persons "$TOKEN_A" "" | python3 -c "import json,sys; print($PID in [x['id'] for x in json.load(sys.stdin)['data']])")" "True"
check "B租户有自己的4个渠道" "$(api GET /api/channels "$TOKEN_B" "" | jlen)" 4

echo "=== 7. 权限分级（MEMBER vs ADMIN） ==="
RS=$(api POST /api/auth/register "" "{\"username\":\"staff$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"小张\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN\"}")
TOKEN_S=$(echo "$RS" | jget "d['data']['accessToken']")
STAFF_ID=$(echo "$RS" | jget "d['data']['member']['id']")
check "加入者角色=MEMBER" "$(echo "$RS" | jget "d['data']['member']['role']")" "MEMBER"
check "MEMBER看不到加入码" "$(echo "$RS" | jget "d['data']['member']['joinCode']")" "None"
check "MEMBER删预设=403" "$(api DELETE "/api/persons/$PID" "$TOKEN_S" "" | jget "d['code']")" 40301
check "MEMBER建人物=403(仅管理员维护名单)" "$(api POST /api/persons "$TOKEN_S" "{\"name\":\"王五\"}" | jget "d['code']")" 40301
check "MEMBER改保留期=403" "$(api PUT /api/retention "$TOKEN_S" "{\"months\":6}" | jget "d['code']")" 40301
check "MEMBER可加渠道" "$(api POST /api/channels "$TOKEN_S" "{\"name\":\"公司账户$SUF\"}" | jget "d['code']")" 0
RS2=$(api POST /api/auth/register "" "{\"username\":\"staff2$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"小李\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN\"}")
TOKEN_S2=$(echo "$RS2" | jget "d['data']['accessToken']")
check "第二位成员加入" "$(echo "$RS2" | jget "d['code']")" 0

echo "=== 8. 数据保护：被引用预设不可删 ==="
check "删被账目引用的人物=409" "$(api DELETE "/api/persons/$PID" "$TOKEN_A" "" | jget "d['code']")" 40902
check "删被引用的渠道=409" "$(api DELETE "/api/channels/$CH2" "$TOKEN_A" "" | jget "d['code']")" 40902

echo "=== 9. 参数校验 ==="
check "金额3位小数被拒" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"123.456\",\"occurAt\":\"2026-11-20 10:00:00\"}" | jget "d['code']")" 40000
check "金额0被拒" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"0.00\",\"occurAt\":\"2026-11-20 10:00:00\"}" | jget "d['code']")" 40000
check "非法direction被拒" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"direction\":\"X\",\"amount\":\"10.00\",\"occurAt\":\"2026-11-20 10:00:00\"}" | jget "d['code']")" 40000
check "非法type被拒" "$(api POST /api/records "$TOKEN_A" "{\"type\":\"X\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"10.00\",\"occurAt\":\"2026-11-20 10:00:00\"}" | jget "d['code']")" 40000

echo "=== 10. 刷新令牌旋转 + 复用检测 ==="
RR=$(api POST /api/auth/refresh "" "{\"refreshToken\":\"$REF_A\"}")
check "刷新成功" "$(echo "$RR" | jget "d['code']")" 0
REF_A2=$(echo "$RR" | jget "d['data']['refreshToken']")
check "旧令牌复用=401" "$(api POST /api/auth/refresh "" "{\"refreshToken\":\"$REF_A\"}" | jget "d['code']")" 40100
check "复用触发泄露保护,新令牌也作废" "$(api POST /api/auth/refresh "" "{\"refreshToken\":\"$REF_A2\"}" | jget "d['code']")" 40100

echo "=== 11. 登录防爆破（限流 + 连错5次锁定） ==="
api POST /api/auth/register "" "{\"username\":\"victim$SUF\",\"password\":\"ONEpw12345678\",\"displayName\":\"V\",\"mode\":\"JOIN\",\"joinCode\":\"$JOIN\"}" >/dev/null
LAST=""
for i in 1 2 3 4 5; do
  LAST=$(api POST /api/auth/login "" "{\"username\":\"victim$SUF\",\"password\":\"wrong-pass-1\"}" | jget "d['code']")
  check "第${i}次错密码=40101" "$LAST" 40101
done
check "第6次(正确密码)=429(限流;账号锁定已同时生效)" "$(api POST /api/auth/login "" "{\"username\":\"victim$SUF\",\"password\":\"ONEpw12345678\"}" | jget "d['code']")" 42902

echo "=== 12. 截图上传安全 ==="
UP=$(up "$TOKEN_S" "$TMP.png" image/png)
check "合法PNG上传成功" "$(echo "$UP" | jget "d['code']")" 0
IMG_PATH=$(echo "$UP" | jget "d['data']['path']")
check "伪造图片(txt)被拒" "$(up "$TOKEN_S" "$TMP.txt" image/png | jget "d['code']")" 40000
check "超大文件(6MB)被拒" "$(up "$TOKEN_S" "$TMP.big" image/png | jget "d['code']")" 40000
check "未认证上传=401" "$(curl -s -X POST -F "file=@$TMP.png;type=image/png" "$BASE/api/uploads" | jget "d['code']")" 40100

echo "=== 13. 账单审批流（成员提交→管理员审批） ==="
NB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"500.00\"}")
check "成员无截图提交=400(截图必填)" "$(echo "$NB" | jget "d['code']")" 40000
SB=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"500.00\",\"imagePath\":\"$IMG_PATH\"}")
check "成员带截图提交=0" "$(echo "$SB" | jget "d['code']")" 0
SBID=$(echo "$SB" | jget "d['data']['id']")
check "提交后状态=PENDING" "$(echo "$SB" | jget "d['data']['status']")" "PENDING"
check "PENDING无日期(不进日历)" "$(echo "$SB" | jget "d['data']['occurAt']")" "None"
check "待审批列表1条" "$(api GET "/api/records?pending=true" "$TOKEN_A" "" | jlen)" "1"
check "成员无权审批=403" "$(api POST "/api/records/$SBID/approve" "$TOKEN_S" "{\"occurAt\":\"2026-12-25 12:00:00\"}" | jget "d['code']")" 40301
AP=$(api POST "/api/records/$SBID/approve" "$TOKEN_A" "{\"occurAt\":\"2026-12-25 12:00:00\",\"amount\":\"501.23\"}")
check "管理员审批通过(补日期)" "$(echo "$AP" | jget "d['code']")" 0
check "审批后状态=APPROVED" "$(echo "$AP" | jget "d['data']['status']")" "APPROVED"
check "审批日期已生效" "$(echo "$AP" | jget "d['data']['occurAt']")" "2026-12-25 12:00:00"
check "管理员可改金额" "$(echo "$AP" | jget "d['data']['amount']")" "501.23"
check "审批单进入12月日历" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | jlen)" "1"
check "成员查待审批列表=403" "$(api GET "/api/records?pending=true" "$TOKEN_S" "" | jget "d['code']")" "40301"
IMG_CODE=$(curl -s -o "$TMP.dl" -w "%{http_code}" -H "Authorization: Bearer $TOKEN_S" "$BASE/api/records/$SBID/image")
check "截图可下载" "$IMG_CODE" "200"
check "截图内容是PNG" "$(od -An -tx1 -N4 "$TMP.dl" | tr -d ' \n')" "89504e47"

echo "=== 14. 驳回 → 显示原因 → 重新提交 ==="
UP2=$(up "$TOKEN_S" "$TMP.png" image/png)
IMG2=$(echo "$UP2" | jget "d['data']['path']")
SB2=$(api POST /api/records "$TOKEN_S" "{\"type\":\"BILL\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"800.00\",\"imagePath\":\"$IMG2\"}")
SB2ID=$(echo "$SB2" | jget "d['data']['id']")
RJ=$(api POST "/api/records/$SB2ID/reject" "$TOKEN_A" "{\"reason\":\"金额对不上\"}")
check "驳回成功" "$(echo "$RJ" | jget "d['code']")" 0
check "状态=REJECTED" "$(echo "$RJ" | jget "d['data']['status']")" "REJECTED"
MINE=$(api GET "/api/records?mine=true" "$TOKEN_S" "")
check "成员可见驳回原因" "$(echo "$MINE" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['status']=='REJECTED' and x['rejectReason']=='金额对不上' for x in d['data']))")" "True"
check "被驳回单不进日历" "$(api GET "/api/records?month=2026-12" "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['status']=='REJECTED'))")" "0"

echo "=== 15. TODO 待办（永久保存，免审批） ==="
TD=$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"999.00\",\"occurAt\":\"2027-01-05 09:00:00\"}")
check "成员建TODO=0(免审批)" "$(echo "$TD" | jget "d['code']")" 0
check "TODO状态为空" "$(echo "$TD" | jget "d['data']['status']")" "None"
TDID=$(echo "$TD" | jget "d['data']['id']")
check "TODO进未来列表" "$(api GET "/api/records?future=true" "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "1"
check "TODO进2027-01月历" "$(api GET "/api/records?month=2027-01" "$TOKEN_A" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(sum(1 for x in d['data'] if x['type']=='TODO'))")" "1"
check "TODO无日期被拒" "$(api POST /api/records "$TOKEN_S" "{\"type\":\"TODO\",\"personId\":$PID,\"channelId\":$CH1,\"amount\":\"1.00\"}" | jget "d['code']")" 40000

echo "=== 16. 人物可见性（防联系人名单泄漏） ==="
HP=$(api POST /api/persons "$TOKEN_A" "{\"name\":\"隐形人\",\"visibleAll\":false,\"memberIds\":[$STAFF_ID]}")
check "管理员建指定可见人物" "$(echo "$HP" | jget "d['code']")" 0
check "被分配成员可见" "$(api GET /api/persons "$TOKEN_S" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['name']=='隐形人' for x in d['data']))")" "True"
check "未分配成员不可见" "$(api GET /api/persons "$TOKEN_S2" "" | python3 -c "import json,sys; d=json.load(sys.stdin); print(any(x['name']=='隐形人' for x in d['data']))")" "False"
check "空名单的非共享人物被拒" "$(api POST /api/persons "$TOKEN_A" "{\"name\":\"孤儿\",\"visibleAll\":false,\"memberIds\":[]}" | jget "d['code']")" 40000
HPID=$(echo "$HP" | jget "d['data']['id']")
check "成员提交不可见人物的账单=拦截" "$(api POST /api/records "$TOKEN_S2" "{\"type\":\"BILL\",\"personId\":$HPID,\"channelId\":$CH1,\"amount\":\"1.00\",\"imagePath\":\"$IMG2\"}" | jget "d['code']")" 40000

echo
echo "========== 结果: $pass 通过 / $fail 失败 =========="
rm -f "$TMP.png" "$TMP.txt" "$TMP.big" "$TMP.dl"
exit $fail
