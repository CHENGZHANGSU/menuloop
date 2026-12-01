package com.menuloop.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.util.ArrayList;
import java.util.List;

/**
 * 采购清单（契约 {@code 02} §F，需求 F02–F05）。
 *
 * <p>一个菜单对应一份清单；由 {@code POST /api/shopping-lists/generate} 生成，
 * 服务端执行 F02–F04（合并、单位换算、FIFO 库存抵扣、不重复）。
 */
@Entity
@Table(
        name = "shopping_list",
        indexes = {
                @Index(name = "idx_sl_family", columnList = "family_id"),
                @Index(name = "idx_sl_menu", columnList = "menu_id")
        }
)
public class ShoppingList extends BaseEntity {

    @Column(name = "family_id", nullable = false, length = 40)
    private String familyId;

    @Column(name = "menu_id", nullable = false, length = 40)
    private String menuId;

    @OneToMany(mappedBy = "shoppingList", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("id ASC")
    private List<ShoppingItem> items = new ArrayList<>();

    protected ShoppingList() {
    }

    public ShoppingList(String familyId, String menuId) {
        this.familyId = familyId;
        this.menuId = menuId;
    }

    @Override
    protected String prefix() {
        return "sl";
    }

    public void addItem(ShoppingItem item) {
        item.setShoppingList(this);
        this.items.add(item);
    }

    public String getFamilyId() {
        return familyId;
    }

    public void setFamilyId(String familyId) {
        this.familyId = familyId;
    }

    public String getMenuId() {
        return menuId;
    }

    public void setMenuId(String menuId) {
        this.menuId = menuId;
    }

    public List<ShoppingItem> getItems() {
        return items;
    }

    public void setItems(List<ShoppingItem> items) {
        this.items = items == null ? new ArrayList<>() : items;
    }
}
