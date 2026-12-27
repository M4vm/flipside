package dev.flipside;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Items to draw as icons. They only exist on screen. Each terminal has its own, so a resource pack loaded later counts. */
final class Icons {
	private final Map<String, ItemStack> made = new HashMap<>();

	/** Empty if the item is unknown or the item list hasn't loaded yet. */
	ItemStack of(String id) {
		ItemStack known = made.get(id);
		if (known != null) return known;
		Look look = Flips.look(id);
		if (look == null) return ItemStack.EMPTY;
		ItemStack stack;
		try {
			stack = make(id, look);
		} catch (RuntimeException e) {
			stack = ItemStack.EMPTY; // a picture is never worth a crash
		}
		made.put(id, stack);
		return stack;
	}

	private static ItemStack make(String id, Look look) {
		var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(look.item()));
		if (item == Items.AIR) return ItemStack.EMPTY;
		ItemStack stack = new ItemStack(item);
		Identifier model = look.model() == null ? null : Identifier.tryParse(look.model());
		// Hypixel's own models are only there while its resource pack is loaded
		if (model != null && Minecraft.getInstance().getResourceManager().getResource(model.withPath(path -> "items/" + path + ".json")).isPresent()) {
			stack.set(DataComponents.ITEM_MODEL, model);
		}
		if (look.skin() != null) {
			var textures = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", look.skin())));
			UUID uuid = UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8));
			stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(uuid, "", textures)));
		}
		if (look.glows()) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		return stack;
	}
}
