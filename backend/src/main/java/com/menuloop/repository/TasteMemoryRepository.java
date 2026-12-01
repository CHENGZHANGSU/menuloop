package com.menuloop.repository;

import com.menuloop.domain.enums.MemoryType;
import com.menuloop.domain.model.TasteMemory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 口味记忆仓储（G03/G05/G06/G07）。 */
public interface TasteMemoryRepository extends JpaRepository<TasteMemory, String> {

    Optional<TasteMemory> findByMemberIdAndRecipeIdAndType(String memberId, String recipeId, MemoryType type);

    /** 某成员对某菜品的全部记忆（{@code 04} §4 {@code activeMemory} 的候选集）。 */
    List<TasteMemory> findByMemberIdAndRecipeId(String memberId, String recipeId);

    List<TasteMemory> findByMemberId(String memberId);

    List<TasteMemory> findByMemberIdInAndRecipeId(List<String> memberIds, String recipeId);

    List<TasteMemory> findByRecipeId(String recipeId);

    List<TasteMemory> findByFamilyIdAndRecipeId(String familyId, String recipeId);

    void deleteByFamilyId(String familyId);
}
