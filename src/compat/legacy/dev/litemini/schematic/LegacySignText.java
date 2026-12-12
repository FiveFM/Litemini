// @until 4
package dev.litemini.schematic;

import java.util.List;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;

/** Before 1.21.5, sign messages were stored as JSON strings instead of NBT text components. */
final class LegacySignText {
	private LegacySignText() {}

	static CompoundTag convert(CompoundTag source) {
		var sign = source.copy();
		for (String side : List.of("front_text", "back_text")) {
			var text = sign.getCompound(side);
			for (String field : List.of("messages", "filtered_messages")) {
				if (!(text.get(field) instanceof ListTag messages)) continue;
				var converted = new ListTag();
				for (var line : messages) {
					converted.add(StringTag.valueOf(component(NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, line)).toString()));
				}
				text.put(field, converted);
			}
		}
		return sign;
	}

	private static JsonElement component(JsonElement value) {
		if (!value.isJsonObject()) return value;
		var object = value.getAsJsonObject();
		// Newer NBT uses an empty key to wrap plain strings in a list of mixed component types.
		if (object.size() == 1 && object.has("")) return component(object.get(""));
		for (String style : List.of("bold", "italic", "underlined", "strikethrough", "obfuscated")) {
			if (object.has(style) && object.get(style).isJsonPrimitive()) {
				var flag = object.getAsJsonPrimitive(style);
				if (flag.isNumber()) object.addProperty(style, flag.getAsInt() != 0);
			}
		}
		for (String field : List.of("extra", "with")) {
			if (object.has(field) && object.get(field).isJsonArray()) {
				var children = object.getAsJsonArray(field);
				for (int i = 0; i < children.size(); i++) children.set(i, component(children.get(i)));
			}
		}
		if (object.has("click_event") && object.get("click_event").isJsonObject()) {
			var click = object.remove("click_event").getAsJsonObject();
			for (String key : List.of("url", "command", "value", "page")) {
				if (click.has(key) && click.get(key).isJsonPrimitive()) {
					click.addProperty("value", click.get(key).getAsString());
					object.add("clickEvent", click);
					break;
				}
			}
		}
		return object;
	}
}
// @end
