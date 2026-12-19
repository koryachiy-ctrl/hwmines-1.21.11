package com.hwmines;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public class HwMinesClient implements ClientModInitializer {
    private static KeyBinding toggleKey;
    private static MineConfig config;
    private static HolyWorldApiService apiService;

    @Override
    public void onInitializeClient() {
        config = MineConfig.load();
        apiService = new HolyWorldApiService(config);
        apiService.start();

        MineHudRenderer hudRenderer = new MineHudRenderer(config, apiService);
        hudRenderer.register();

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("hwmines", "main"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.hwmines.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_M,
                category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                config.hudEnabled = !config.hudEnabled;
                config.save();
                if (client.player != null) {
                    client.player.sendMessage(
                            Text.literal("§b[HWMines] §fHUD шахт: " + (config.hudEnabled ? "§aВКЛ" : "§cВЫКЛ")),
                            true
                    );
                }
            }
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> apiService.stop());

        registerCommands();
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("hwmines")
                    .executes(ctx -> {
                        config.hudEnabled = !config.hudEnabled;
                        config.save();
                        ctx.getSource().sendFeedback(Text.literal("§b[HWMines] §fHUD: " + (config.hudEnabled ? "§aВКЛ" : "§cВЫКЛ")));
                        return 1;
                    })
                    .then(ClientCommandManager.literal("refresh")
                            .executes(ctx -> {
                                apiService.refreshNow();
                                ctx.getSource().sendFeedback(Text.literal("§b[HWMines] §fОбновление данных с API..."));
                                return 1;
                            }))
                    .then(ClientCommandManager.literal("server")
                            .then(ClientCommandManager.argument("name", StringArgumentType.word())
                                    .executes(ctx -> {
                                        config.serverFilter = StringArgumentType.getString(ctx, "name");
                                        config.save();
                                        apiService.refreshNow();
                                        ctx.getSource().sendFeedback(Text.literal("§b[HWMines] §fФильтр сервера: §e" + config.serverFilter));
                                        return 1;
                                    })))
                    .then(ClientCommandManager.literal("onlymines")
                            .then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
                                    .executes(ctx -> {
                                        config.onlyMines = BoolArgumentType.getBool(ctx, "enabled");
                                        config.save();
                                        apiService.refreshNow();
                                        ctx.getSource().sendFeedback(Text.literal("§b[HWMines] §fТолько шахты: §e" + config.onlyMines));
                                        return 1;
                                    })))
                    .then(ClientCommandManager.literal("pos")
                            .then(ClientCommandManager.argument("x", IntegerArgumentType.integer(0, 4000))
                                    .then(ClientCommandManager.argument("y", IntegerArgumentType.integer(0, 4000))
                                            .executes(ctx -> {
                                                config.hudX = IntegerArgumentType.getInteger(ctx, "x");
                                                config.hudY = IntegerArgumentType.getInteger(ctx, "y");
                                                config.save();
                                                ctx.getSource().sendFeedback(Text.literal("§b[HWMines] §fПозиция HUD: §e" + config.hudX + ", " + config.hudY));
                                                return 1;
                                            }))))
            );
        });
    }
}
