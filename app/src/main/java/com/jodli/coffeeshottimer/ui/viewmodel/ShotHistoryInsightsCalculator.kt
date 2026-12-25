package com.jodli.coffeeshottimer.ui.viewmodel

import com.jodli.coffeeshottimer.R
import com.jodli.coffeeshottimer.data.model.Shot
import com.jodli.coffeeshottimer.domain.usecase.GetShotQualityAnalysisUseCase
import com.jodli.coffeeshottimer.ui.util.BeanStatus
import com.jodli.coffeeshottimer.ui.util.BeanStatusConstants
import com.jodli.coffeeshottimer.ui.util.StringResourceProvider
import com.jodli.coffeeshottimer.ui.util.calculateBeanStatus

/**
 * Pure calculation helper for Shot History coaching insights and per-bean shot achievements.
 */
internal class ShotHistoryInsightsCalculator(
    private val getShotQualityAnalysisUseCase: GetShotQualityAnalysisUseCase,
    private val stringResourceProvider: StringResourceProvider
) {

    fun calculateCoachingInsights(
        shots: List<Shot>,
        beanId: String?,
        beanName: String?
    ): CoachingInsights? {
        if (shots.isEmpty()) return null

        val recentTrend = calculateRecentTrend(shots, beanId, beanName)
        val dialInStatus = getDialInStatus(shots, beanId, beanName)
        return if (recentTrend != null || dialInStatus != null) {
            CoachingInsights(
                beanId = beanId,
                beanName = beanName,
                recentTrend = recentTrend,
                dialInStatus = dialInStatus
            )
        } else {
            null
        }
    }

    fun getAchievementForShot(
        shot: Shot,
        allShots: List<Shot>,
        beanName: String
    ): Achievement? = when {
        isFirstPerfectForBean(shot, allShots) -> Achievement(
            type = AchievementType.FIRST_PERFECT,
            label = stringResourceProvider.getString(R.string.achievement_first_perfect, beanName),
            beanId = shot.beanId,
            beanName = beanName
        )
        isDialInMilestone(shot, allShots) -> Achievement(
            type = AchievementType.DIALED_IN,
            label = stringResourceProvider.getString(R.string.achievement_dialed_in, beanName),
            beanId = shot.beanId,
            beanName = beanName
        )
        else -> isBeanConsistencyMilestone(shot, allShots)?.let { streak ->
            Achievement(
                type = AchievementType.CONSISTENCY,
                label = stringResourceProvider.getString(
                    R.string.achievement_consistency_streak,
                    streak,
                    beanName
                ),
                beanId = shot.beanId,
                beanName = beanName
            )
        }
    }

    private fun calculateRecentTrend(
        shots: List<Shot>,
        beanId: String?,
        beanName: String?
    ): RecentTrend? {
        val recentShots = shots
            .filter { beanId == null || it.beanId == beanId }
            .take(MAX_RECENT_SHOTS)
        if (recentShots.size < MIN_SHOTS_FOR_TREND) return null

        var perfectCount = 0
        var goodCount = 0
        var totalQuality = 0

        recentShots.forEach { shot ->
            val quality = getShotQualityAnalysisUseCase.calculateShotQualityScore(shot, shots)
            totalQuality += quality

            when {
                quality >= BeanStatusConstants.SCORE_PERFECT_THRESHOLD -> perfectCount++
                quality >= BeanStatusConstants.SCORE_GOOD_THRESHOLD -> goodCount++
            }
        }

        val avgQuality = totalQuality / recentShots.size
        val message = buildConsistencyMessage(
            shotCount = recentShots.size,
            perfectCount = perfectCount,
            goodCount = goodCount,
            beanName = beanName
        )

        return RecentTrend(
            shotCount = recentShots.size,
            perfectShotCount = perfectCount,
            goodShotCount = goodCount,
            averageQualityScore = avgQuality,
            consistencyMessage = message
        )
    }

    private fun buildConsistencyMessage(
        shotCount: Int,
        perfectCount: Int,
        goodCount: Int,
        beanName: String?
    ): String = when {
        perfectCount >= 2 -> if (beanName != null) {
            stringResourceProvider.getString(
                R.string.coaching_recent_trend_perfect_with_bean,
                shotCount,
                beanName,
                perfectCount
            )
        } else {
            stringResourceProvider.getString(
                R.string.coaching_recent_trend_perfect,
                shotCount,
                perfectCount
            )
        }
        perfectCount + goodCount >= shotCount - 1 -> if (beanName != null) {
            stringResourceProvider.getString(
                R.string.coaching_recent_trend_consistent_with_bean,
                beanName,
                perfectCount,
                goodCount
            )
        } else {
            stringResourceProvider.getString(
                R.string.coaching_recent_trend_consistent,
                perfectCount,
                goodCount
            )
        }
        perfectCount + goodCount >= shotCount / 2 -> if (beanName != null) {
            stringResourceProvider.getString(
                R.string.coaching_recent_trend_progress_with_bean,
                beanName
            )
        } else {
            stringResourceProvider.getString(R.string.coaching_recent_trend_progress)
        }
        else -> if (beanName != null) {
            stringResourceProvider.getString(
                R.string.coaching_recent_trend_exploring_with_bean,
                beanName
            )
        } else {
            stringResourceProvider.getString(R.string.coaching_recent_trend_exploring)
        }
    }

    private fun getDialInStatus(
        shots: List<Shot>,
        beanId: String?,
        beanName: String?
    ): DialInStatus? {
        val beanShots = beanId?.let { id ->
            shots.filter { it.beanId == id }.sortedBy { it.timestamp }
        }
        if (beanShots == null || beanName == null || beanShots.size < BeanStatusConstants.MIN_SHOTS_FOR_DIAL_IN) {
            return null
        }

        val beanStatus = calculateBeanStatus(beanShots, getShotQualityAnalysisUseCase)
        val isDialedIn = beanStatus == BeanStatus.DIALED_IN
        val shotsToDialIn = if (isDialedIn) findDialInPoint(beanShots) else null
        val message = if (isDialedIn) {
            stringResourceProvider.getString(
                R.string.coaching_dial_in_achieved,
                beanName,
                shotsToDialIn ?: beanShots.size
            )
        } else {
            stringResourceProvider.getString(
                R.string.coaching_dial_in_exploring,
                beanName,
                beanShots.size
            )
        }

        return DialInStatus(
            isDialedIn = isDialedIn,
            shotCount = beanShots.size,
            shotsToDialIn = shotsToDialIn,
            statusMessage = message
        )
    }

    private fun findDialInPoint(beanShots: List<Shot>): Int? {
        val minShots = BeanStatusConstants.MIN_SHOTS_FOR_DIAL_IN
        val matchIndex = (0..beanShots.size - minShots).firstOrNull { index ->
            beanShots.subList(index, index + minShots).all { shot ->
                getShotQualityAnalysisUseCase.calculateShotQualityScore(shot, beanShots) >=
                    BeanStatusConstants.DIAL_IN_MIN_SCORE
            }
        }
        return matchIndex?.plus(minShots)
    }

    private fun isFirstPerfectForBean(shot: Shot, allShots: List<Shot>): Boolean {
        val quality = getShotQualityAnalysisUseCase.calculateShotQualityScore(shot, allShots)
        if (quality < BeanStatusConstants.SCORE_PERFECT_THRESHOLD) return false

        return allShots
            .filter { it.beanId == shot.beanId && it.timestamp < shot.timestamp }
            .none {
                getShotQualityAnalysisUseCase.calculateShotQualityScore(it, allShots) >=
                    BeanStatusConstants.SCORE_PERFECT_THRESHOLD
            }
    }

    private fun isDialInMilestone(shot: Shot, allShots: List<Shot>): Boolean {
        val beanShots = allShots
            .filter { it.beanId == shot.beanId }
            .sortedBy { it.timestamp }

        val minShots = BeanStatusConstants.MIN_SHOTS_FOR_DIAL_IN
        val shotIndex = beanShots.indexOfFirst { it.id == shot.id }
        val hasEnoughShots = shotIndex >= minShots - 1
        val lastThreeGood = hasEnoughShots && beanShots
            .subList(shotIndex - (minShots - 1), shotIndex + 1)
            .all {
                getShotQualityAnalysisUseCase.calculateShotQualityScore(it, allShots) >=
                    BeanStatusConstants.DIAL_IN_MIN_SCORE
            }

        val previouslyDialedIn = lastThreeGood && shotIndex >= minShots && beanShots
            .subList(shotIndex - minShots, shotIndex)
            .all {
                getShotQualityAnalysisUseCase.calculateShotQualityScore(it, allShots) >=
                    BeanStatusConstants.DIAL_IN_MIN_SCORE
            }

        return lastThreeGood && !previouslyDialedIn
    }

    private fun isBeanConsistencyMilestone(shot: Shot, allShots: List<Shot>): Int? {
        val quality = getShotQualityAnalysisUseCase.calculateShotQualityScore(shot, allShots)
        val beanShots = allShots
            .filter { it.beanId == shot.beanId }
            .sortedBy { it.timestamp }
        val shotIndex = beanShots.indexOfFirst { it.id == shot.id }
        if (quality < BeanStatusConstants.DIAL_IN_MIN_SCORE || shotIndex < 0) return null

        val streakCount = countConsecutiveGoodShots(beanShots, shotIndex)
        return when {
            streakCount == BeanStatusConstants.MIN_SHOTS_FOR_DIAL_IN -> streakCount
            streakCount == MAX_RECENT_SHOTS -> streakCount
            streakCount >= CONSISTENCY_MILESTONE_TEN &&
                streakCount % CONSISTENCY_MILESTONE_INTERVAL == 0 -> streakCount
            else -> null
        }
    }

    private fun countConsecutiveGoodShots(beanShots: List<Shot>, fromIndex: Int): Int {
        var count = 0
        for (i in fromIndex downTo 0) {
            val score = getShotQualityAnalysisUseCase.calculateShotQualityScore(
                beanShots[i],
                beanShots
            )
            if (score >= BeanStatusConstants.DIAL_IN_MIN_SCORE) {
                count++
            } else {
                break
            }
        }
        return count
    }

    private companion object {
        const val MIN_SHOTS_FOR_TREND = 3
        const val MAX_RECENT_SHOTS = 5
        const val CONSISTENCY_MILESTONE_TEN = 10
        const val CONSISTENCY_MILESTONE_INTERVAL = 5
    }
}
