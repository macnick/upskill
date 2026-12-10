package com.proxify.upskill.skills.progress

import com.proxify.upskill.skills.path.PathService
import com.proxify.upskill.skills.path.StoredPath
import com.proxify.upskill.skills.path.persistence.PathRepository
import org.springframework.stereotype.Service
import java.util.UUID

/**
 * Re-plans the stored path of a profile after the learner falls behind or changes their pace.
 *
 * Lives in `skills.progress` rather than `skills.path` because falling behind is a progress concern:
 * re-planning consumes the statuses this feature owns, while [PathService.generate] stays the only
 * place a path is ever created or replaced from scratch.
 *
 * The rules themselves are in [Replanner]; this class only loads, delegates and saves.
 */
@Service
class ReplanService(
    private val pathService: PathService,
    private val replanner: Replanner,
    private val repository: PathRepository,
) {
    /**
     * Re-plans the path of [profileId] after [missedDays] missed days, at [newMinutesPerDay] minutes a
     * day when one is given, and returns the path as it stands afterwards.
     *
     * @throws com.proxify.upskill.skills.path.PathNotFoundException if the profile has no path yet
     */
    fun replan(
        profileId: UUID,
        missedDays: Int,
        newMinutesPerDay: Int?,
    ): StoredPath {
        val path = pathService.get(profileId)
        return repository.update(replanner.replan(path, missedDays, newMinutesPerDay))
    }
}
