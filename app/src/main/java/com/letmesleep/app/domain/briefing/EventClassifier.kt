package com.letmesleep.app.domain.briefing

/**
 * Classifies each event along two strictly orthogonal editorial dimensions:
 * 1. Domain category (所属领域): 校园要闻 / 工作要闻 / 私人来信 / 家庭消息 / 生活服务 / 社群动态 / 值得关注
 * 2. Event change type (事件变化类型): 新增 / 补充 / 延期 / 提前 / 改期 / 取消 / 恢复 / 待确认
 *
 * Strictly relies on real observable notification facts and structured event statuses — NEVER uses
 * internal guard decision reasoning phrases (e.g., "建议提前准备", "回家以后处理") as domain/change cues.
 */
object EventClassifier {

    data class ClassificationResult(
        val domainCategory: String,
        val changeType: String?
    )

    private val campusKeywords = listOf(
        "实验", "报告", "课程", "作业", "考试", "期末", "期中", "学院", "班级", "导师",
        "教务", "论文", "答辩", "选课", "校园", "宿舍", "查寝", "查宿舍", "宿管", "教室", "学号"
    )
    private val workKeywords = listOf(
        "项目", "例会", "会议", "评审会", "评审", "研发", "产品设计", "设计评审",
        "周报", "需求", "上线", "发布", "加班", "客户",
        "合同", "审批", "汇报", "值班", "工单", "故障", "告警", "老板", "同事", "工作"
    )
    private val serviceKeywords = listOf(
        "快递", "驿站", "丰巢", "菜鸟", "取件", "取货", "外卖", "缴费", "水电",
        "物业", "银行", "账单", "航班", "机票", "车票", "高铁", "医院", "挂号"
    )
    private val familySenderOrConvKeywords = listOf(
        "爸爸", "妈妈", "老妈", "老爸", "爸妈", "家人", "家庭", "弟弟", "妹妹", "哥哥", "姐姐", "爷爷", "奶奶", "外公", "外婆"
    )
    private val postponeCues = listOf("延后至", "延后到", "推迟至", "推迟到", "顺延至", "顺延到", "延期至", "延期到", "延期")
    private val advanceCues = listOf("提前至", "提前到", "改早到", "提前到今早", "提前到今天")
    private val rescheduleCues = listOf("改期", "改至", "改到", "调整至", "调整到", "重定为", "时间调整", "改在")
    private val explicitCancelCues = listOf("已取消", "通知取消", "活动取消", "例会取消", "会议取消", "作废", "不再举行", "停办", "停课", "取消原")
    private val ignoreCancelFalsePositives = listOf("取消订阅", "取消关注", "退订", "不取消")
    private val restoreCues = listOf("已恢复", "恢复执行", "恢复进行", "照常进行", "照常举行", "没有取消", "未取消", "重新开放")
    private val supplementCues = listOf("补充", "另外", "附带", "还需", "还要", "同时需", "一并")

    fun classify(
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?
    ): ClassificationResult {
        val factualVisibleMessages = evMessages
            .filter { it.visibility != "MISSING" && it.content.isNotBlank() }
            .joinToString(" ") { it.content }
        // Only strip neutral title; do NOT feed ev.reason or decision boilerplate
        val factCorpus = "${ev.conversationLabel} ${ev.title} $factualVisibleMessages"
        val convAndSenders = "${ev.conversationLabel} ${evMessages.joinToString(" ") { it.senderLabel }}"

        val domainCategory = when {
            convAndSenders.containsAny(familySenderOrConvKeywords) -> "家庭消息"
            factCorpus.containsAny(campusKeywords) -> "校园要闻"
            factCorpus.containsAny(workKeywords) -> "工作要闻"
            factCorpus.containsAny(serviceKeywords) -> "生活服务"
            // Only infer family from message text when not in work/campus/service and speaks directly about home/family affairs
            ev.conversationType == "PRIVATE" &&
                (factualVisibleMessages.contains("家里") || factualVisibleMessages.contains("父母")) &&
                !factualVisibleMessages.contains("回家以后处理") -> "家庭消息"
            ev.conversationType == "PRIVATE" -> "私人来信"
            ev.conversationType == "GROUP" -> "社群动态"
            else -> "值得关注"
        }

        val changeType = resolveChangeType(ev, evMessages, factualVisibleMessages, progression)
        return ClassificationResult(domainCategory = domainCategory, changeType = changeType)
    }

    private fun resolveChangeType(
        ev: BriefingSourceEvent,
        evMessages: List<BriefingSourceMessage>,
        visibleContent: String,
        progression: EventProgressionAnalyzer.ProgressionAnalysis?
    ): String? {
        if (progression?.hasConflict == true) return "存在冲突"
        if (ev.status == "CANCELLED" && progression?.isRestored != true) return "取消"
        if (progression?.isRestored == true || visibleContent.containsAny(restoreCues)) return "恢复"

        // Check cancellation false-positive protection if status isn't CANCELLED
        val hasRealCancel = visibleContent.containsAny(explicitCancelCues) &&
            !visibleContent.containsAny(ignoreCancelFalsePositives) &&
            progression?.steps?.any { it.changeKind == EventChangeKind.CANCELLED && !it.isSuperseded } == true
        if (hasRealCancel) return "取消"

        if (ev.status == "UPDATED" || progression != null) {
            return when {
                visibleContent.containsAny(postponeCues) -> "延期"
                visibleContent.containsAny(advanceCues) -> "提前"
                visibleContent.containsAny(rescheduleCues) ||
                    progression?.steps?.any { it.changeKind == EventChangeKind.EXPLICIT_REPLACEMENT } == true -> "改期"
                progression?.steps?.any { it.changeKind == EventChangeKind.SUPPLEMENT } == true -> "补充"
                ev.status == "UPDATED" -> "改期"
                progression?.steps?.any { it.changeKind == EventChangeKind.UNCONFIRMED } == true -> "待确认"
                else -> "补充"
            }
        }

        val allMissingOrVague = evMessages.isEmpty() ||
            evMessages.all { it.visibility == "MISSING" || it.content.isBlank() } ||
            ev.requiresUser == "UNKNOWN" && visibleContent.length <= 6
        if (allMissingOrVague || progression?.steps?.any { it.changeKind == EventChangeKind.UNCONFIRMED } == true) {
            return "待确认"
        }
        return if (visibleContent.containsAny(supplementCues)) "补充" else "新增"
    }

    private fun String.containsAny(keywords: List<String>): Boolean =
        keywords.any { this.contains(it, ignoreCase = true) }
}
