package vorga.phazeclient.implement.hud;

import vorga.phazeclient.implement.features.modules.hud.ArmorHud;
import vorga.phazeclient.implement.features.modules.hud.DayCounterHud;
import vorga.phazeclient.implement.features.modules.hud.RectHudModule;
import vorga.phazeclient.implement.features.modules.hud.SessionTimeHud;
import vorga.phazeclient.implement.features.modules.hud.WailaHud;
import vorga.phazeclient.implement.features.modules.hud.TimeHud;
import vorga.phazeclient.implement.features.modules.other.AutoSprint;
import vorga.phazeclient.implement.features.modules.other.StreamerMode;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

final class HudInfoText {
    private HudInfoText() {}

    static String formatDurabilityText(ArmorHud module, ItemStack stack) {
        if (!stack.isDamageableItem()) {
            return "-";
        }
        int remaining = Math.max(0, stack.getMaxDamage() - stack.getDamageValue());
        return module.formatDurability(remaining, stack.getMaxDamage());
    }

    static String getSprintHudText(Minecraft client) {
        if (client.player == null || client.options == null) {
            return "Not Sprinting";
        }
        if (client.player.getAbilities().flying && client.options.keyShift.isDown()) {
            return "Flying Descending";
        }
        if (client.player.getAbilities().flying) {
            return "Flying";
        }
        if (client.options.keyShift.isDown() || client.player.isShiftKeyDown()) {
            return "Sneaking (Key Held)";
        }
        AutoSprint autoSprint = AutoSprint.getInstance();
        boolean autoSprintActive = autoSprint.isEnabled() && autoSprint.showInSprintHud.isValue();
        if (client.options.keySprint.isDown()) {
            return autoSprintActive ? "Sprinting (AutoSprint)" : "Sprinting (Key Held)";
        }
        if (client.player.isSprinting()) {
            return autoSprintActive ? "Sprinting (AutoSprint)" : "Sprinting (Vanilla)";
        }
        return "Not Sprinting";
    }

    static String getDayCounterText(Minecraft client) {
        DayCounterHud module = DayCounterHud.getInstance();
        if (client.level == null) {
            return module.reverseOrder.isValue() ? "Day: 0" : "0 Days";
        }
        long days = Math.max(0L, client.level.getGameTime() / 24000L) + 1;
        if (module.reverseOrder.isValue()) {
            return "Day: " + days;
        }
        return days + (days == 1L ? " Day" : " Days");
    }

    static String getTimeHudText(TimeHud module, Minecraft client) {
        LocalTime now = LocalTime.now();
        boolean is24 = module.hour24.isValue();
        boolean wantSeconds = module.showSeconds.isValue();
        String pattern;
        if (is24) {
            pattern = wantSeconds ? "H:mm:ss" : "H:mm";
        } else if (module.showAmPm.isValue()) {
            pattern = wantSeconds ? "h:mm:ss a" : "h:mm a";
        } else {
            pattern = wantSeconds ? "h:mm:ss" : "h:mm";
        }
        String time = now.format(DateTimeFormatter.ofPattern(pattern, Locale.US));
        if (module.showPhase.isValue() && client != null && client.level != null) {
            TimeHud.Phase phase = module.phaseForTime(client.level.getOverworldClockTime());
            String label = module.colorPhase.isValue() ? phase.colorCode + phase.label + "§r" : phase.label;
            return time + " " + label;
        }
        return time;
    }

    static String getSessionText(SessionTimeHud module) {
        long elapsed = Math.max(0L, System.currentTimeMillis() - module.getSessionStartMs());
        long ms = elapsed % 1000L;
        long totalSec = elapsed / 1000L;
        long sec = totalSec % 60L;
        long totalMin = totalSec / 60L;
        long min = totalMin % 60L;
        long hours = totalMin / 60L;
        String mode = module.displayOption.getSelected();
        return switch (mode) {
            case "12h 34m 56s" -> String.format(Locale.US, "%dh %dm %ds", hours, min, sec);
            case "123.456s" -> String.format(Locale.US, "%.3fs", elapsed / 1000.0);
            case "12:34" -> String.format(Locale.US, "%02d:%02d", hours, min);
            case "12:34:56.789" -> String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, min, sec, ms);
            default -> String.format(Locale.US, "%02d:%02d:%02d", hours, min, sec);
        };
    }

    static boolean usesBrackets(RectHudModule module) {
        return module != null && !module.background.isValue() && module.showBrackets.isValue();
    }

    static String wrapTextWithBrackets(String text, RectHudModule module) {
        if (usesBrackets(module)) {
            return "[" + text + "]";
        }
        return text;
    }

    static String directionLabel(int deg, boolean showIntermediate) {
        return switch (deg) {
            case 0 -> "S";
            case 45 -> showIntermediate ? "SE" : "";
            case 90 -> "W";
            case 135 -> showIntermediate ? "SW" : "";
            case 180 -> "N";
            case 225 -> showIntermediate ? "NW" : "";
            case 270 -> "E";
            case 315 -> showIntermediate ? "NE" : "";
            default -> String.valueOf(deg);
        };
    }

    static String getBiomeName(Minecraft client, BlockPos pos) {
        if (client.level == null) {
            return "Unknown";
        }
        return client.level.getBiome(pos).unwrapKey()
                .map(key -> toTitleCase(key.identifier().getPath()))
                .orElse("Unknown");
    }

    static int getBiomeColor(Minecraft client, BlockPos pos) {
        if (client.level == null) {
            return 0xFFFF55;
        }
        String biomeId = client.level.getBiome(pos).unwrapKey()
                .map(key -> key.identifier().getPath())
                .orElse("");
        return switch (biomeId) {
            case "river", "frozen_river" -> 0x55AAFF;
            case "ocean", "deep_ocean", "cold_ocean", "deep_cold_ocean", "lukewarm_ocean", "deep_lukewarm_ocean" -> 0x3388DD;
            case "warm_ocean" -> 0x55CCEE;
            case "frozen_ocean", "deep_frozen_ocean" -> 0xAADDFF;
            case "desert" -> 0xFFDD55;
            case "beach" -> 0xFFEE88;
            case "snowy_beach" -> 0xDDEEFF;
            case "plains", "sunflower_plains" -> 0x88DD44;
            case "meadow" -> 0x77DD66;
            case "forest", "flower_forest" -> 0x44BB33;
            case "birch_forest", "old_growth_birch_forest" -> 0x88CC55;
            case "dark_forest" -> 0x336622;
            case "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga" -> 0x559944;
            case "snowy_taiga" -> 0xDDEEFF;
            case "snowy_plains", "ice_spikes", "snowy_slopes", "frozen_peaks" -> 0xFFFFFF;
            case "jungle", "bamboo_jungle", "sparse_jungle" -> 0x33BB22;
            case "savanna", "savanna_plateau", "windswept_savanna" -> 0xBBAA44;
            case "badlands", "eroded_badlands", "wooded_badlands" -> 0xDD7733;
            case "swamp", "mangrove_swamp" -> 0x668855;
            case "mushroom_fields" -> 0xCC77CC;
            case "stony_shore", "windswept_hills", "windswept_gravelly_hills", "windswept_forest", "stony_peaks" -> 0xAAAAAA;
            case "grove" -> 0xBBDDAA;
            case "jagged_peaks" -> 0xCCDDEE;
            case "cherry_grove" -> 0xFFAACC;
            case "the_nether", "nether_wastes" -> 0xFF5533;
            case "soul_sand_valley" -> 0x774433;
            case "crimson_forest" -> 0xDD3344;
            case "warped_forest" -> 0x22BBAA;
            case "basalt_deltas" -> 0x888888;
            case "the_end", "end_highlands", "end_midlands", "end_barrens", "small_end_islands" -> 0xDDDD88;
            case "the_void" -> 0x555555;
            case "deep_dark" -> 0x224455;
            case "lush_caves", "dripstone_caves" -> 0x66BB55;
            default -> 0xFFFF55;
        };
    }

    static String toTitleCase(String value) {
        String[] parts = value.replace('_', ' ').split(" ");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                builder.append(part.substring(1));
            }
        }
        return builder.isEmpty() ? value : builder.toString();
    }

    static String getFacingShort(Direction direction) {
        return switch (direction) {
            case NORTH -> "N";
            case SOUTH -> "S";
            case EAST -> "E";
            case WEST -> "W";
            default -> "";
        };
    }

    static String getFacing8Point(float yaw) {
        float normalized = ((yaw % 360.0f) + 360.0f) % 360.0f;
        if (normalized >= 337.5f || normalized < 22.5f) return "S";
        if (normalized < 67.5f) return "SW";
        if (normalized < 112.5f) return "W";
        if (normalized < 157.5f) return "NW";
        if (normalized < 202.5f) return "N";
        if (normalized < 247.5f) return "NE";
        if (normalized < 292.5f) return "E";
        return "SE";
    }

    static String getDirectionXSign(String facing) {
        return switch (facing) {
            case "E", "NE", "SE" -> "+";
            case "W", "NW", "SW" -> "-";
            default -> "";
        };
    }

    static String getDirectionZSign(String facing) {
        return switch (facing) {
            case "S", "SE", "SW" -> "+";
            case "N", "NE", "NW" -> "-";
            default -> "";
        };
    }

    static int getServerPing(Minecraft client) {
        if (client.getConnection() == null || client.player == null) {
            return 0;
        }
        PlayerInfo entry = client.getConnection().getPlayerInfo(client.player.getUUID());
        return entry == null ? 0 : Math.max(0, entry.getLatency());
    }

    static String getKeyLabel(Component keyText) {
        String value = keyText == null ? "" : keyText.getString();
        if (value == null || value.isBlank()) {
            return "?";
        }
        if (value.length() > 3) {
            return value.substring(0, 3).toUpperCase(Locale.ROOT);
        }
        return value.toUpperCase(Locale.ROOT);
    }

    static String getEffectName(MobEffectInstance effect) {
        String name = effect.getEffect().value().getDisplayName().getString();
        int amplifier = effect.getAmplifier();
        if (amplifier >= 1) {
            name = name + " " + toRoman(amplifier + 1);
        }
        return name;
    }

    static String toRoman(int number) {
        return switch (number) {
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            case 6 -> "VI";
            case 7 -> "VII";
            case 8 -> "VIII";
            case 9 -> "IX";
            case 10 -> "X";
            default -> String.valueOf(number);
        };
    }

    static String formatEffectDuration(MobEffectInstance effect) {
        if (effect.isInfiniteDuration()) {
            return "\u221E";
        }
        int totalSeconds = Math.max(0, effect.getDuration() / 20);
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format(Locale.US, "%02d:%02d", minutes, seconds);
    }

    static String getWailaText(Minecraft client) {
        WailaHud waila = WailaHud.getInstance();
        if (client.player == null || client.level == null) {
            return waila.alwaysShow.isValue() ? "No target" : "";
        }

        HitResult hit = client.player.pick(4.5, 0.0f, false);
        
        if (hit.getType() == HitResult.Type.MISS) {
            return waila.alwaysShow.isValue() ? "No target" : "";
        }

        StringBuilder sb = new StringBuilder();

        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = ((BlockHitResult)hit).getBlockPos();
            BlockState state = client.level.getBlockState(pos);
            Block block = state.getBlock();

            String blockName = block.getName().getString();
            sb.append(blockName);

            if (waila.showCoordinates.isValue()
                    && !StreamerMode.getInstance().isHideCoordinatesEnabled()) {
                sb.append("\n(").append(pos.getX())
                  .append(", ").append(pos.getY())
                  .append(", ").append(pos.getZ())
                  .append(')');
            }

            if (waila.showCorrectTool.isValue()) {
                sb.append("\nCorrect Tool: ").append(resolveCorrectTool(state));
            }

            if (waila.showBreakTime.isValue()) {
                if (client.player.isCreative()) {
                    sb.append("\nBreak Time: Instant");
                } else {
                    float hardness = state.getDestroySpeed(client.level, pos);
                    if (hardness <= 0) {
                        sb.append("\nBreak Time: Instant");
                    } else {
                        float breakSpeed = client.player.getDestroySpeed(state);
                        if (breakSpeed <= 0) {
                            sb.append("\nBreak Time: Never");
                        } else {
                            boolean canHarvest = client.player.hasCorrectToolForDrops(state);
                            int divider = canHarvest ? 30 : 100;
                            float breakTime = hardness / breakSpeed * divider / 20.0f;
                            if (breakTime < 0.05f) {
                                sb.append("\nBreak Time: Instant");
                            } else {
                                sb.append(String.format("\nBreak Time: %.2fs", breakTime));
                            }
                        }
                    }
                }
            }

        } else if (hit.getType() == HitResult.Type.ENTITY && waila.showEntities.isValue()) {
            Entity entity = ((EntityHitResult)hit).getEntity();
            String entityName = entity.getName().getString();
            sb.append(entityName);
            
            EntityType<?> entityType = entity.getType();
            sb.append("\nType: ").append(entityType.getDescription().getString());
        }

        return sb.toString();
    }

    static String resolveCorrectTool(BlockState state) {
        String tier = "";
        if (state.is(BlockTags.NEEDS_DIAMOND_TOOL)) {
            tier = "Diamond ";
        } else if (state.is(BlockTags.NEEDS_IRON_TOOL)) {
            tier = "Iron ";
        } else if (state.is(BlockTags.NEEDS_STONE_TOOL)) {
            tier = "Stone ";
        }
        if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) return tier + "Pickaxe";
        if (state.is(BlockTags.MINEABLE_WITH_AXE))     return tier + "Axe";
        if (state.is(BlockTags.MINEABLE_WITH_SHOVEL))  return tier + "Shovel";
        if (state.is(BlockTags.MINEABLE_WITH_HOE))     return tier + "Hoe";
        if (state.is(BlockTags.SWORD_EFFICIENT))  return "Sword";
        return "Hand";
    }

    static ItemStack getWailaIcon(Minecraft client) {
        WailaHud waila = WailaHud.getInstance();
        if (!waila.showIcon.isValue()) {
            return null;
        }
        
        if (client.player == null || client.level == null) {
            return null;
        }

        HitResult hit = client.player.pick(4.5, 0.0f, false);
        
        if (hit.getType() == HitResult.Type.MISS) {
            return new ItemStack(Items.BARRIER);
        }

        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = ((BlockHitResult)hit).getBlockPos();
            BlockState state = client.level.getBlockState(pos);
            Block block = state.getBlock();
            
            Item item = block.asItem();
            if (item != Items.AIR) {
                return new ItemStack(item);
            }
        } else if (hit.getType() == HitResult.Type.ENTITY && waila.showEntities.isValue()) {
            Entity entity = ((EntityHitResult)hit).getEntity();
            
            if (entity.getType() == EntityTypes.ITEM_FRAME || entity.getType() == EntityTypes.GLOW_ITEM_FRAME) {
                net.minecraft.world.entity.decoration.ItemFrame itemFrame = (net.minecraft.world.entity.decoration.ItemFrame)entity;
                ItemStack heldItem = itemFrame.getItem();
                if (!heldItem.isEmpty()) {
                    return heldItem;
                }
            }
            
            try {
                String entityName = entity.getType().getDescription().getString().toLowerCase().replace(" ", "_");
                Identifier spawnEggId = Identifier.fromNamespaceAndPath("minecraft", entityName + "_spawn_egg");
                Item spawnEgg = BuiltInRegistries.ITEM.getValue(spawnEggId);
                if (spawnEgg != null && spawnEgg != Items.AIR) {
                    return new ItemStack(spawnEgg);
                }
            } catch (Exception e) {
            }
            
            return new ItemStack(Items.BARRIER);
        }

        return null;
    }
}
