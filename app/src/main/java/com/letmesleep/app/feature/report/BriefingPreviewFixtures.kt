package com.letmesleep.app.feature.report

import com.letmesleep.app.domain.briefing.BriefingArticle
import com.letmesleep.app.domain.briefing.BriefingContent
import com.letmesleep.app.domain.briefing.BriefingEventTimeline
import com.letmesleep.app.domain.briefing.BriefingGenerationSource
import com.letmesleep.app.domain.briefing.BriefingGenerationState
import com.letmesleep.app.domain.briefing.BriefingGuardNote
import com.letmesleep.app.domain.briefing.BriefingIssue
import com.letmesleep.app.domain.briefing.BriefingOverviewMetrics
import com.letmesleep.app.domain.briefing.BriefingSection
import com.letmesleep.app.domain.briefing.BriefingShortNewsItem
import com.letmesleep.app.domain.briefing.BriefingTimelineStep
import com.letmesleep.app.domain.briefing.BriefingTodoItem
import com.letmesleep.app.domain.briefing.BriefingUrgentAlert
import com.letmesleep.app.domain.briefing.EventChangeKind
import com.letmesleep.app.domain.policy.RestMode
import com.letmesleep.app.ui.components.UiFormatters

/**
 * Strictly isolated synthetic preview fixtures for Compose Previews and first-run sample preview.
 * Never persisted into the user's Room database.
 */
object BriefingPreviewFixtures {

    // 2026-12-16 00:15 -> 2026-12-16 07:42 (UTC+8): exact diff is 7h 27m = 26,820,000 ms
    private const val DEC_16_START = 1797351300000L
    private const val DEC_16_END = 1797378120000L
    private const val DEC_16_DURATION = DEC_16_END - DEC_16_START

    fun fullNightIssue(
        isFallback: Boolean = false,
        hasGaps: Boolean = false,
        isGenerating: Boolean = false
    ): BriefingIssue {
        val lead = BriefingArticle(
            articleId = "preview-lead-1",
            title = "实验报告提交期限延至今日15时",
            subtitle = "提交时间延长六小时，报告模板与提交方式保持不变。",
            category = "校园要闻",
            changeLabel = "延期",
            sourceLabel = "软件工程一班群 · 张老师等",
            timeLabel = "06:30",
            leadText = null,
            paragraphs = listOf(
                "软件工程一班群今晨发布最新通知，原定上午 9 时截止的实验报告顺延至下午 3 时。",
                "助教昨晚补充的 PDF 学号命名与真机运行日志要求仍然有效，提交前需一并核对。"
            ),
            latestStatus = null,
            userRelation = null,
            nextAction = "提交前请核对文件命名与运行日志附件。",
            guardDecisionSummary = "值守研判动作：无需提前打扰睡眠，已随晨间闹钟顺延至醒后处理。",
            deadlineLabel = "今日 15:00",
            isUrgent = false,
            isLeadStory = true,
            totalRelatedMessageCount = 3,
            viewableEvidenceCount = 3,
            purgedEvidenceCount = 0,
            preRestMessageCount = 2,
            eventIds = listOf("ev-report"),
            evidenceIds = listOf("m1", "m2", "m3")
        )

        val timeline = BriefingEventTimeline(
            eventId = "ev-report",
            title = "实验报告提交安排变更",
            sourceLabel = "软件工程一班群",
            finalEffectiveStatus = "当前截止：今日 15:00（此前补充命名与日志要求仍有效）",
            isExpandedByDefault = false,
            collapsedSummary = "事件进展 · 3次更新\n提交时间由 09:00 调整至 15:00，其他已确认要求保持不变",
            steps = listOf(
                BriefingTimelineStep(
                    timeLabel = "昨晚 22:30",
                    description = "张老师：原定今日 09:00 前提交实验报告",
                    isSuperseded = true,
                    evidenceMessageId = "m1",
                    changeKind = EventChangeKind.NEW_REQUIREMENT,
                    supersededTargetLabel = "原定 09:00 截止已被今晨通知替代"
                ),
                BriefingTimelineStep(
                    timeLabel = "昨晚 23:15",
                    description = "助教：补充 PDF 学号命名及真机运行日志要求",
                    isSuperseded = false,
                    evidenceMessageId = "m2",
                    changeKind = EventChangeKind.SUPPLEMENT
                ),
                BriefingTimelineStep(
                    timeLabel = "06:30",
                    description = "张老师：截止时间延后至今日 15:00，模板不变",
                    isSuperseded = false,
                    isLatestEffective = true,
                    evidenceMessageId = "m3",
                    changeKind = EventChangeKind.EXPLICIT_REPLACEMENT
                )
            ),
            evidenceIds = listOf("m1", "m2", "m3")
        )

        val sections = listOf(
            BriefingSection(
                sectionId = "sec-private",
                title = "私人来信",
                articles = listOf(
                    BriefingArticle(
                        articleId = "preview-sec-1",
                        title = "林同学询问周六聚餐时间与地点偏好",
                        category = "私人来信",
                        sourceLabel = "林同学",
                        timeLabel = "01:18",
                        paragraphs = listOf(
                            "林同学昨晚发来消息询问周六中午或晚上聚餐哪种更方便，并提到如果选校门口那家需要提前一天留位。"
                        ),
                        nextAction = "上午有空时回复倾向的时段即可。",
                        totalRelatedMessageCount = 1,
                        viewableEvidenceCount = 1,
                        eventIds = listOf("ev-dinner"),
                        evidenceIds = listOf("m4")
                    )
                )
            ),
            BriefingSection(
                sectionId = "sec-life",
                title = "生活服务",
                articles = listOf(
                    BriefingArticle(
                        articleId = "preview-sec-2",
                        title = "北门驿站快递已入柜，今晚九点前可取",
                        category = "生活服务",
                        sourceLabel = "菜鸟驿站通知",
                        timeLabel = "07:05",
                        paragraphs = listOf(
                            "你的一件包裹已于今晨存放至北门丰巢柜，当日顺路取出即可避免超期。"
                        ),
                        totalRelatedMessageCount = 1,
                        viewableEvidenceCount = 1,
                        eventIds = listOf("ev-parcel"),
                        evidenceIds = listOf("m5")
                    )
                )
            )
        )

        val shortNews = listOf(
            BriefingShortNewsItem(
                id = "sn-1",
                source = "302 宿舍群",
                summary = "室友讨论了周六聚餐菜系与出发时间，目前尚未拍板。",
                timeLabel = "00:42",
                messageCount = 11
            ),
            BriefingShortNewsItem(
                id = "sn-2",
                source = "前端技术交流群",
                summary = "群友分享了一篇 Compose 列表性能调优笔记及若干工具链接。",
                timeLabel = "02:15",
                messageCount = 7
            )
        )

        val todos = listOf(
            BriefingTodoItem(
                eventId = "ev-report",
                conversationId = "c1",
                title = "提交实验报告",
                sourceLabel = "软件工程一班群",
                urgencyTag = "已改期",
                status = "UPDATED",
                deadlineLabel = "12月16日 15:00",
                latestEffectiveSummary = "截止延后至今日 15:00 · 预计耗时约 40 分钟",
                wakeRecordLabel = "已延后至醒后处理",
                estimatedMinutes = 40
            ),
            BriefingTodoItem(
                eventId = "ev-dinner",
                conversationId = "c2",
                title = "回复周六聚餐时间",
                sourceLabel = "林同学",
                urgencyTag = "需回复",
                status = "OPEN",
                latestEffectiveSummary = "确认周六中午或晚上方便",
                estimatedMinutes = 5
            )
        )

        val gaps = if (hasGaps) listOf("03:12 至 03:16 通知监听曾短暂中断（系统回收监听服务）") else emptyList()

        return BriefingIssue(
            sessionId = "preview-night-026",
            issueNumber = 26,
            publicationDateIso = "2026-12-16",
            yearMonth = "2026-12",
            restMode = RestMode.NIGHT,
            editionLabel = "夜间睡眠版",
            greetingText = "早上好",
            restStartAtMillis = DEC_16_START,
            restEndAtMillis = DEC_16_END,
            generatedAtMillis = DEC_16_END,
            generationState = when {
                isGenerating -> BriefingGenerationState.AI_GENERATING
                isFallback -> BriefingGenerationState.LOCAL_FALLBACK
                else -> BriefingGenerationState.AI_READY
            },
            generationSource = when {
                isFallback -> BriefingGenerationSource.LOCAL_FALLBACK
                isGenerating -> BriefingGenerationSource.LOCAL
                else -> BriefingGenerationSource.AI
            },
            content = BriefingContent(
                headline = "实验报告提交期限延至今日15时",
                introduction = "早上好。实验报告提交期限延至下午三点，林同学询问周六聚餐时间，北门驿站另有一件快递待取。",
                overviewMetrics = BriefingOverviewMetrics(
                    capturedMessageCount = 42,
                    organizedEventCount = 3,
                    articleCount = 3,
                    shortNewsCount = 2,
                    todoCount = 2
                ),
                leadArticles = listOf(lead),
                timelines = listOf(timeline),
                sections = sections,
                shortNews = shortNews,
                todos = todos,
                guardNote = BriefingGuardNote(
                    restDurationMillis = DEC_16_DURATION,
                    capturedMessageCount = 42,
                    organizedEventCount = 3,
                    actualWakeCount = 0,
                    hasCoverageGaps = hasGaps,
                    coverageGapSummaries = gaps,
                    aiFallbackUsed = isFallback,
                    summarySentence = "本次休息持续 ${UiFormatters.formatDurationChinese(DEC_16_DURATION)}，期间新捕获 42 条通知（另参考 2 条休前背景），整理出 3 件事项，期间未主动提前唤醒你。",
                    honestyFootnote = if (hasGaps) {
                        "覆盖说明：休息期间存在监听中断记录，中断时段内可能有通知未被收录。"
                    } else {
                        "覆盖说明：仅记录系统实际投递到通知栏且本应用可读取的内容；折叠或未弹窗通知可能无法收录。"
                    }
                ),
                closingNote = "愿你睡得安心，醒得从容。",
                editorialNotice = if (isFallback) "本期采用本地整理，部分内容未经过 AI 编辑。" else null
            ),
            isSyntheticPreview = true
        )
    }

    fun napIssue(): BriefingIssue {
        val base = fullNightIssue()
        return base.copy(
            sessionId = "preview-nap-027",
            issueNumber = 27,
            restMode = RestMode.NAP,
            editionLabel = "午后小憩版",
            greetingText = "下午好",
            restStartAtMillis = DEC_16_START + 14 * 3600_000L,
            restEndAtMillis = DEC_16_START + 14 * 3600_000L + 45 * 60_000L,
            content = base.content.copy(
                headline = "教务群确认下午四点线下答疑照常进行",
                introduction = "下午好。45 分钟小憩期间共收到 9 条消息，教务群刚确认下午四点答疑不变，其余群聊均为日常交流。",
                overviewMetrics = BriefingOverviewMetrics(
                    capturedMessageCount = 9,
                    articleCount = 1,
                    todoCount = 1
                ),
                leadArticles = emptyList(),
                timelines = emptyList(),
                sections = listOf(
                    BriefingSection(
                        sectionId = "nap-sec",
                        title = "校园动态",
                        articles = listOf(
                            BriefingArticle(
                                articleId = "nap-a1",
                                title = "下午四点课程答疑地点不变",
                                category = "校园动态",
                                sourceLabel = "软件工程一班群",
                                timeLabel = "14:35",
                                paragraphs = listOf("助教在群内确认今日 16:00 的实验答疑仍在 3 号楼 204 室举行，带上电脑即可。"),
                                deadlineLabel = "今日 16:00",
                                evidenceIds = listOf("m-nap")
                            )
                        )
                    )
                ),
                shortNews = listOf(
                    BriefingShortNewsItem("nap-s1", "302 宿舍群", "大家约好傍晚五点半一起去食堂吃晚饭。", "14:22", 4)
                ),
                todos = listOf(
                    BriefingTodoItem(
                        eventId = "ev-nap",
                        conversationId = "c1",
                        title = "参加 16:00 实验答疑",
                        sourceLabel = "软件工程一班群",
                        urgencyTag = "即将到期",
                        status = "OPEN",
                        deadlineLabel = "12月16日 16:00",
                        latestEffectiveSummary = "需携带电脑前往 3 号楼 204 室"
                    )
                ),
                guardNote = base.content.guardNote.copy(
                    restDurationMillis = 45 * 60_000L,
                    capturedMessageCount = 9,
                    organizedEventCount = 1,
                    summarySentence = "本次休息持续 45分钟，共捕获 9 条通知，整理出 1 件事项，期间未主动提前唤醒你。"
                ),
                closingNote = "下午的节奏不急不缓，先喝杯水再出发吧。"
            )
        )
    }

    fun urgentHeadlineIssue(): BriefingIssue {
        val base = fullNightIssue()
        val urgentLead = BriefingArticle(
            articleId = "urgent-1",
            title = "导师临时调整答辩时间至今日上午十点半",
            subtitle = "原定明日的预答辩提前，请尽快确认材料",
            category = "紧急要闻",
            sourceLabel = "课题组核心群 · 王教授 · 3 条消息",
            timeLabel = "06:12",
            leadText = "课题组临时通知今早 10:30 进行中期预答辩，所有汇报成员需提前 15 分钟到场调试设备。",
            paragraphs = listOf(
                "06:10 导师发布临时日程变动，因外校评委行程调整，原定明早的预答辩改至今日 10:30 在信工楼 A302 进行。",
                "应用已于 06:30 触发提前安全唤醒，并为你留出充分准备时间。"
            ),
            latestStatus = null,
            userRelation = null,
            nextAction = "请立即检查汇报材料并准备出发。",
            deadlineLabel = "今日 10:15",
            isUrgent = true,
            isLeadStory = true,
            totalRelatedMessageCount = 3,
            viewableEvidenceCount = 3,
            evidenceIds = listOf("u1", "u2", "u3")
        )
        val urgentEnd = DEC_16_START + 6 * 3600_000L + 15 * 60_000L
        return base.copy(
            restEndAtMillis = urgentEnd,
            content = base.content.copy(
                headline = "导师临时调整答辩时间至今日上午十点半",
                introduction = "早上好。凌晨收到一条需要优先应对的重要日程变化：导师将预答辩提前至今日上午十点半，系统已按安全时间提前唤醒你。",
                overviewMetrics = BriefingOverviewMetrics(
                    capturedMessageCount = 18,
                    articleCount = 3,
                    todoCount = 1
                ),
                urgentAlert = BriefingUrgentAlert(
                    label = "优先关注：${urgentLead.title}",
                    targetArticleId = urgentLead.articleId
                ),
                leadArticles = listOf(urgentLead),
                todos = listOf(
                    BriefingTodoItem(
                        eventId = "ev-urgent",
                        conversationId = "c-lab",
                        title = "参加课题组中期预答辩",
                        sourceLabel = "课题组核心群",
                        urgencyTag = "今日必办",
                        status = "OPEN",
                        deadlineLabel = "12月16日 10:15",
                        latestEffectiveSummary = "今日 10:15 前至信工楼 A302 调试设备",
                        wakeRecordLabel = "已响铃唤醒 (06:30)",
                        isUrgent = true
                    )
                ),
                guardNote = base.content.guardNote.copy(
                    restDurationMillis = 6 * 3600_000L + 15 * 60_000L,
                    capturedMessageCount = 18,
                    organizedEventCount = 2,
                    actualWakeCount = 1,
                    summarySentence = "本次休息持续 6小时15分，期间新捕获 18 条通知，整理出 2 件事项，期间共触发 1 次提前唤醒。"
                )
            )
        )
    }

    fun fewMessagesIssue(): BriefingIssue {
        val base = fullNightIssue()
        val fewEnd = DEC_16_START + 7 * 3600_000L + 30 * 60_000L
        return base.copy(
            restEndAtMillis = fewEnd,
            content = base.content.copy(
                headline = "陈同学发来周末登山邀请",
                introduction = "早上好。休息期间只收到来自「陈同学」的一条简短消息，整体节奏平静。",
                isCompactSingleMessage = true,
                overviewMetrics = BriefingOverviewMetrics(
                    capturedMessageCount = 1,
                    articleCount = 1,
                    todoCount = 0
                ),
                leadArticles = emptyList(),
                timelines = emptyList(),
                sections = listOf(
                    BriefingSection(
                        sectionId = "sec-single",
                        title = "私人来信",
                        articles = listOf(
                            BriefingArticle(
                                articleId = "single-1",
                                title = "陈同学分享了周末活动消息",
                                category = "私人来信",
                                sourceLabel = "陈同学",
                                timeLabel = "23:54",
                                totalRelatedMessageCount = 1,
                                viewableEvidenceCount = 1,
                                evidenceIds = listOf("s1"),
                                paragraphs = listOf("陈同学在 23:54 发来消息：「这周六如果天气好，要不要一起去紫金山走一圈？」")
                            )
                        )
                    )
                ),
                shortNews = emptyList(),
                todos = emptyList(),
                guardNote = base.content.guardNote.copy(
                    restDurationMillis = 7 * 3600_000L + 30 * 60_000L,
                    capturedMessageCount = 1,
                    organizedEventCount = 0,
                    summarySentence = "本次休息持续 7小时30分，期间新捕获 1 条通知，未发现需要紧急处理的新事项。"
                )
            )
        )
    }

    fun quietIssue(): BriefingIssue {
        val base = fullNightIssue()
        val quietEnd = DEC_16_START + 7 * 3600_000L + 50 * 60_000L
        return base.copy(
            restEndAtMillis = quietEnd,
            content = base.content.copy(
                headline = "本期一切平静",
                introduction = "早上好。在你休息期间，没有捕获到新的消息。可以从容地开始接下来的安排。",
                isQuietEdition = true,
                overviewMetrics = BriefingOverviewMetrics(
                    capturedMessageCount = 0,
                    articleCount = 0,
                    todoCount = 0
                ),
                leadArticles = emptyList(),
                timelines = emptyList(),
                sections = emptyList(),
                shortNews = emptyList(),
                todos = emptyList(),
                guardNote = base.content.guardNote.copy(
                    restDurationMillis = 7 * 3600_000L + 50 * 60_000L,
                    capturedMessageCount = 0,
                    organizedEventCount = 0,
                    summarySentence = "本次休息持续 7小时50分，期间新捕获 0 条通知，期间未主动提前唤醒你。"
                )
            )
        )
    }
}
