package com.menuloop.repository;

import com.menuloop.domain.model.ShoppingList;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** 采购清单仓储（F02–F05）。 */
public interface ShoppingListRepository extends JpaRepository<ShoppingList, String> {

    Optional<ShoppingList> findFirstByFamilyIdOrderByCreatedAtDesc(String familyId);

    Optional<ShoppingList> findByIdAndFamilyId(String id, String familyId);

    Optional<ShoppingList> findFirstByFamilyIdAndMenuIdOrderByCreatedAtDesc(String familyId, String menuId);

    List<ShoppingList> findByFamilyId(String familyId);

    void deleteByFamilyId(String familyId);
}
