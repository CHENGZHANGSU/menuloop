package com.menuloop.repository;

import com.menuloop.domain.model.Vote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** 投票仓储（E03/E06/E07）。 */
public interface VoteRepository extends JpaRepository<Vote, String> {

    /** 某周期某菜品的全部有效投票（唯一键保证每成员至多一条）。 */
    List<Vote> findByCycleIdAndRecipeId(String cycleId, String recipeId);

    List<Vote> findByCycleId(String cycleId);

    List<Vote> findByCycleIdAndMemberId(String cycleId, String memberId);

    /** upsert 用：定位已有记录以更新而非新增（E03 / I10）。 */
    Optional<Vote> findByCycleIdAndRecipeIdAndMemberId(String cycleId, String recipeId, String memberId);

    /** 参与人数 = 周期内投票的去重成员数（{@code 04} §8 {@code participantCount}）。 */
    @Query("SELECT COUNT(DISTINCT v.memberId) FROM Vote v WHERE v.cycleId = :cycleId")
    long countDistinctVoters(@Param("cycleId") String cycleId);

    @Query("SELECT DISTINCT v.memberId FROM Vote v WHERE v.cycleId = :cycleId")
    List<String> findDistinctVoterIds(@Param("cycleId") String cycleId);

    void deleteByCycleId(String cycleId);
}
