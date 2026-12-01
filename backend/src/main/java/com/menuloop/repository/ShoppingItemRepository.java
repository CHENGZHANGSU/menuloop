package com.menuloop.repository;

import com.menuloop.domain.enums.PurchaseState;
import com.menuloop.domain.model.ShoppingItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** 采购项仓储（F05/F06/F07）。 */
public interface ShoppingItemRepository extends JpaRepository<ShoppingItem, String> {

    List<ShoppingItem> findByShoppingListId(String shoppingListId);

    List<ShoppingItem> findByShoppingListIdAndState(String shoppingListId, PurchaseState state);

    /** 待采购项计数（首页 B03 待办）。 */
    long countByShoppingListFamilyIdAndState(String familyId, PurchaseState state);
}
