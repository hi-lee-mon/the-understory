package com.understory.salvage;

import com.understory.content.ContentDefinitions.LorePageDefinition;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

import java.util.List;

/** VS-16：配置定義から拾得物スタックを作る。 */
public final class SalvageObjectFactory {
    private SalvageObjectFactory() {
    }

    private static List<Filterable<Component>> lorePages(LorePageDefinition lorePage) {
        List<String> pages = lorePage.pageData().pages().isEmpty()
                ? List.of(lorePage.pageData().body())
                : lorePage.pageData().pages();
        return pages.stream()
                .map(page -> Filterable.passThrough((Component) com.understory.font.UnderstoryFonts.body(page)))
                .toList();
    }

    public static ItemStack createStack(String placementId, PlacementDefinition placement, LorePageDefinition lorePage) {
        ResourceLocation itemId = ResourceLocation.parse(placement.itemId());
        Item item = BuiltInRegistries.ITEM.get(itemId);
        if (item == Items.AIR) {
            throw new IllegalStateException("salvage_object の item_id が未登録です: " + placement.itemId());
        }
        ItemStack stack = new ItemStack(item);
        if (lorePage != null) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal(lorePage.pageData().title()));
            if (stack.is(Items.WRITTEN_BOOK)) {
                stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                        Filterable.passThrough(lorePage.pageData().title()),
                        "",
                        0,
                        lorePages(lorePage),
                        true));
            }
        }
        stack.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new SalvageObjectData(
                placementId,
                placement.layer(),
                placement.lorePageId(),
                placement.targetUuid()));
        if (!placement.originType().isEmpty() || placement.ownerUuid().isPresent() || !placement.ownerName().isEmpty()) {
            stack.set(UnderstoryDataComponents.ORIGIN.get(), new OriginData(
                    placement.ownerUuid(),
                    placement.ownerName(),
                    placement.discardedLocation(),
                    placement.originType(),
                    placement.flavor()));
        }
        return stack;
    }
}
