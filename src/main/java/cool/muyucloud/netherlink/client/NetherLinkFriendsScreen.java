package cool.muyucloud.netherlink.client;

import com.classfront.classfrontmod.friends.presence.FriendPresenceLabel;
import com.mojang.authlib.GameProfile;
import cool.muyucloud.netherlink.link.exception.LinkFailures;
import cool.muyucloud.netherlink.link.model.*;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class NetherLinkFriendsScreen extends Screen {
    private static final Component TITLE = Component.translatable("netherlink.friends.title");
    private static final Component FRIENDS_TAB_TITLE = Component.translatable("netherlink.friends.tab.friends");
    private static final Component REQUESTS_TAB_TITLE = Component.translatable("netherlink.friends.tab.requests");
    private static final int LIST_ROW_HEIGHT = 36;
    private static final int BUTTON_WIDTH = 90;
    private static final int BUTTON_GAP = 4;
    private static final int FOOTER_HEIGHT = 58;

    private final Screen parent;
    private final boolean allowJoin;
    private ClientFriendService service;
    private ClientFriendService.Snapshot snapshot = new ClientFriendService.Snapshot(List.of(), List.of(), List.of());
    private TabManager tabManager;
    private TabNavigationBar tabNavigation;
    private FriendsTab friendsTab;
    private RequestsTab requestsTab;
    private Component status = Component.translatable("netherlink.friends.loading").withStyle(ChatFormatting.GRAY);

    public NetherLinkFriendsScreen(Screen parent, boolean allowJoin) {
        super(TITLE);
        this.parent = parent;
        this.allowJoin = allowJoin;
    }

    @Override
    protected void init() {
        ClientLinkSettings.applyConfiguredService(this.minecraft);
        this.service = new ClientFriendService(this.minecraft);
        this.friendsTab = new FriendsTab();
        this.requestsTab = new RequestsTab();
        this.tabManager = new TabManager(
            this::addRenderableWidget,
            this::removeWidget
        );
        this.tabNavigation = TabNavigationBar.builder(this.tabManager, this.width)
            .addTabs(this.friendsTab, this.requestsTab)
            .build();
        this.addRenderableWidget(this.tabNavigation);
        this.tabNavigation.selectTab(0, false);
        this.repositionElements();
        this.refresh();
    }

    @Override
    protected void repositionElements() {
        if (this.tabNavigation == null || this.tabManager == null) {
            return;
        }
        this.tabNavigation.setWidth(this.width);
        this.tabNavigation.arrangeElements();
        int top = this.tabNavigation.getRectangle().bottom();
        this.tabManager.setTabArea(new ScreenRectangle(0, top, this.width, this.height - top));
    }

    private void refresh() {
        this.status = Component.translatable("netherlink.friends.loading").withStyle(ChatFormatting.GRAY);
        this.setRefreshActive(false);
        this.service.refresh().whenComplete((result, error) -> this.minecraft.execute(() -> {
            this.setRefreshActive(true);
            if (error != null) {
                this.status = Component.translatable("netherlink.friends.error", failureText(LinkFailures.from(error))).withStyle(ChatFormatting.RED);
                return;
            }
            this.snapshot = result;
            this.friendsTab.setSnapshot(result);
            this.requestsTab.setSnapshot(result);
            this.status = Component.translatable("netherlink.friends.loaded", result.friends().size()).withStyle(ChatFormatting.GRAY);
        }));
    }

    private void setRefreshActive(boolean active) {
        if (this.friendsTab != null) {
            this.friendsTab.refreshButton.active = active;
        }
        if (this.requestsTab != null) {
            this.requestsTab.refreshButton.active = active;
        }
    }

    private void runFriendAction(CompletableFuture<LinkFriendActionOutcome> action, String successKey) {
        this.status = Component.translatable("netherlink.friends.working").withStyle(ChatFormatting.GRAY);
        action.whenComplete((outcome, error) -> this.minecraft.execute(() -> {
            if (error != null) {
                this.status = Component.translatable("netherlink.friends.error", failureText(LinkFailures.from(error))).withStyle(ChatFormatting.RED);
            } else if (outcome.result() == LinkFriendActionResult.SUCCESS) {
                this.status = Component.translatable(successKey).withStyle(ChatFormatting.GREEN);
                this.refresh();
            } else {
                Component detail = outcome.failure() != null ? failureText(outcome.failure()) : actionResultText(outcome.result());
                this.status = Component.translatable("netherlink.friends.result", detail).withStyle(ChatFormatting.RED);
            }
        }));
    }

    private void join(ClientFriendService.Friend friend, ClientFriendService.Instance instance) {
        this.join(friend.profileId(), friend.name(), instance);
    }

    private void join(UUID profileId, String name, ClientFriendService.Instance instance) {
        String presenceId = instance.presenceId();
        if (presenceId == null) {
            return;
        }
        this.status = Component.translatable("netherlink.friends.joining", name).withStyle(ChatFormatting.YELLOW);
        this.minecraft.setScreen(new NetherLinkJoinScreen(this, profileId, presenceId, name));
    }

    @Override
    public void render(@NotNull GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (this.tabManager != null && this.tabManager.getCurrentTab() == this.friendsTab && this.friendsTab.list.children().isEmpty()) {
            graphics.drawCenteredString(this.font, this.friendsTab.emptyMessage().copy().withStyle(ChatFormatting.GRAY), this.width / 2, this.friendsTab.list.top() + 18, -1);
        } else if (this.tabManager != null && this.tabManager.getCurrentTab() == this.requestsTab && this.requestsTab.list.children().isEmpty()) {
            graphics.drawCenteredString(
                this.font,
                Component.translatable("netherlink.friends.requests.empty").withStyle(ChatFormatting.GRAY),
                this.width / 2,
                this.requestsTab.list.top() + 18,
                -1
            );
        }
        graphics.drawCenteredString(this.font, this.status, this.width / 2, this.height - 49, -1);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    private static void positionButtons(List<Button> buttons, int screenWidth, int y) {
        int totalWidth = buttons.size() * BUTTON_WIDTH + Math.max(0, buttons.size() - 1) * BUTTON_GAP;
        int x = (screenWidth - totalWidth) / 2;
        for (Button button : buttons) {
            button.setPosition(x, y);
            x += BUTTON_WIDTH + BUTTON_GAP;
        }
    }

    private final class FriendsTab implements Tab {
        private final SelectionList list = new SelectionList(
            NetherLinkFriendsScreen.this.minecraft,
            ignored4 -> this.updateButtons(),
            this::activate
        );
        private final StringWidget heading = new StringWidget(FRIENDS_TAB_TITLE, NetherLinkFriendsScreen.this.font);
        // ClassFront：实例不允许展开查看，这里只保留「加入 / 删除 / 刷新 / 完成」。
        private final Button joinButton = Button.builder(Component.translatable("netherlink.friends.join"), ignored6 -> this.joinSelected()).width(BUTTON_WIDTH).build();
        private final Button removeButton = Button.builder(Component.translatable("netherlink.friends.remove"), ignored7 -> this.removeSelected()).width(BUTTON_WIDTH).build();
        private final Button refreshButton = Button.builder(Component.translatable("netherlink.friends.refresh"), ignored9 -> NetherLinkFriendsScreen.this.refresh()).width(BUTTON_WIDTH).build();
        private final Button doneButton = Button.builder(CommonComponents.GUI_DONE, ignored10 -> NetherLinkFriendsScreen.this.onClose()).width(BUTTON_WIDTH).build();

        @Override
        public @NotNull Component getTabTitle() {
            return FRIENDS_TAB_TITLE;
        }

        @Override
        public void visitChildren(Consumer<AbstractWidget> consumer) {
            consumer.accept(this.heading);
            consumer.accept(this.list);
            consumer.accept(this.joinButton);
            consumer.accept(this.removeButton);
            consumer.accept(this.refreshButton);
            consumer.accept(this.doneButton);
        }

        @Override
        public void doLayout(ScreenRectangle area) {
            this.positionHeading(area.top() + 7);
            int listTop = area.top() + 22;
            this.list.updateSizeAndPosition(NetherLinkFriendsScreen.this.width, NetherLinkFriendsScreen.this.height - FOOTER_HEIGHT - listTop, listTop);
            this.layoutFooter();
        }

        private void positionHeading(int y) {
            int textWidth = NetherLinkFriendsScreen.this.font.width(this.heading.getMessage());
            int width = Math.clamp(NetherLinkFriendsScreen.this.width - 16, 0, textWidth);
            this.heading.setWidth(width);
            this.heading.setPosition((NetherLinkFriendsScreen.this.width - width) / 2, y);
        }

        private void setSnapshot(ClientFriendService.Snapshot snapshot) {
            this.rebuild();
        }

        private void rebuild() {
            this.heading.setMessage(FRIENDS_TAB_TITLE);
            List<Row> rows = new ArrayList<>();
            if (!snapshot.selfInstances().isEmpty() && snapshot.selfProfileId() != null) {
                rows.add(new SelfPresenceRow(snapshot.selfProfileId(), this.selfName(), snapshot.selfInstances()));
            }
            snapshot.friends().stream().map(friend -> (Row)new FriendRow(friend)).forEach(rows::add);
            this.list.setRows(rows);
            this.positionHeading(this.heading.getY());
            this.layoutFooter();
            this.updateButtons();
        }

        private void activate(Row row) {
            this.joinSelected();
        }

        private void joinSelected() {
            Row selected = this.list.getSelected();
            ClientFriendService.Instance instance = FriendPresenceLabel.joinTarget(this.instances(selected));
            if (instance == null) {
                return;
            }
            if (selected instanceof FriendRow row) {
                NetherLinkFriendsScreen.this.join(row.friend, instance);
            } else if (selected instanceof SelfPresenceRow row && snapshot.selfProfileId() != null) {
                NetherLinkFriendsScreen.this.join(snapshot.selfProfileId(), row.name, instance);
            }
        }

        private void removeSelected() {
            if (this.list.getSelected() instanceof FriendRow row) {
                NetherLinkFriendsScreen.this.runFriendAction(
                    NetherLinkFriendsScreen.this.service.remove(row.friend.profileId()),
                    "netherlink.friends.removed"
                );
            }
        }

        private void layoutFooter() {
            this.joinButton.visible = allowJoin;
            List<Button> buttons = allowJoin
                ? List.of(this.joinButton, this.removeButton, this.refreshButton, this.doneButton)
                : List.of(this.removeButton, this.refreshButton, this.doneButton);
            positionButtons(buttons, NetherLinkFriendsScreen.this.width, NetherLinkFriendsScreen.this.height - 28);
        }

        private void updateButtons() {
            Row selected = this.list.getSelected();
            this.removeButton.active = selected instanceof FriendRow;
            this.joinButton.active = allowJoin
                && FriendPresenceLabel.joinTarget(this.instances(selected)) != null
                && !ClientJoinController.hasOutgoingJoin();
        }

        /** 选中行背后的实例清单 —— 列表里不再展示实例，但加入时仍需要它。 */
        private List<ClientFriendService.Instance> instances(@Nullable Row selected) {
            if (selected instanceof FriendRow row) {
                return row.friend.instances();
            }
            if (selected instanceof SelfPresenceRow row && snapshot.selfProfileId() != null) {
                return row.instances;
            }
            return List.of();
        }

        private Component emptyMessage() {
            return Component.translatable("netherlink.friends.empty");
        }

        private String selfName() {
            return snapshot.selfName().isBlank()
                ? NetherLinkFriendsScreen.this.minecraft.getUser().getName()
                : snapshot.selfName();
        }
    }

    private final class RequestsTab implements Tab {
        private final EditBox addName = new EditBox(NetherLinkFriendsScreen.this.font, 0, 0, 220, 20, Component.translatable("netherlink.friends.add"));
        private final Button addButton = Button.builder(Component.translatable("netherlink.friends.add"), ignored11 -> this.addFriend()).width(86).build();
        private final SelectionList list = new SelectionList(NetherLinkFriendsScreen.this.minecraft, ignored12 -> this.updateButtons(), ignored13 -> this.activateSelected());
        private final Button acceptButton = Button.builder(Component.translatable("netherlink.friends.accept"), ignored14 -> this.acceptSelected()).width(BUTTON_WIDTH).build();
        private final Button declineButton = Button.builder(Component.translatable("netherlink.friends.decline"), ignored15 -> this.declineSelected()).width(BUTTON_WIDTH).build();
        private final Button refreshButton = Button.builder(Component.translatable("netherlink.friends.refresh"), ignored16 -> NetherLinkFriendsScreen.this.refresh()).width(BUTTON_WIDTH).build();
        private final Button doneButton = Button.builder(CommonComponents.GUI_DONE, ignored17 -> NetherLinkFriendsScreen.this.onClose()).width(BUTTON_WIDTH).build();

        private RequestsTab() {
            this.addName.setHint(Component.translatable("netherlink.friends.add.hint"));
            this.addName.setMaxLength(16);
        }

        @Override
        public @NotNull Component getTabTitle() {
            return REQUESTS_TAB_TITLE;
        }

        @Override
        public void visitChildren(Consumer<AbstractWidget> consumer) {
            consumer.accept(this.addName);
            consumer.accept(this.addButton);
            consumer.accept(this.list);
            consumer.accept(this.acceptButton);
            consumer.accept(this.declineButton);
            consumer.accept(this.refreshButton);
            consumer.accept(this.doneButton);
        }

        @Override
        public void doLayout(ScreenRectangle area) {
            int inputLeft = (NetherLinkFriendsScreen.this.width - 310) / 2;
            this.addName.setPosition(inputLeft, area.top() + 7);
            this.addButton.setPosition(inputLeft + 224, area.top() + 7);
            int listTop = area.top() + 34;
            this.list.updateSizeAndPosition(NetherLinkFriendsScreen.this.width, NetherLinkFriendsScreen.this.height - FOOTER_HEIGHT - listTop, listTop);
            positionButtons(
                List.of(this.acceptButton, this.declineButton, this.refreshButton, this.doneButton),
                NetherLinkFriendsScreen.this.width,
                NetherLinkFriendsScreen.this.height - 28
            );
        }

        private void setSnapshot(ClientFriendService.Snapshot snapshot) {
            List<Row> rows = new ArrayList<>();
            snapshot.incoming().forEach(request -> rows.add(new RequestRow(request)));
            snapshot.outgoing().forEach(request -> rows.add(new RequestRow(request)));
            this.list.setRows(rows);
            this.updateButtons();
        }

        private void addFriend() {
            String name = this.addName.getValue().trim();
            if (!name.isEmpty()) {
                this.addName.setValue("");
                NetherLinkFriendsScreen.this.runFriendAction(
                    NetherLinkFriendsScreen.this.service.add(name),
                    "netherlink.friends.added"
                );
            }
        }

        private void activateSelected() {
            if (this.list.getSelected() instanceof RequestRow row && row.request.relationship() == LinkFriendRelationship.INCOMING) {
                this.acceptSelected();
            }
        }

        private void acceptSelected() {
            if (this.list.getSelected() instanceof RequestRow row && row.request.relationship() == LinkFriendRelationship.INCOMING) {
                NetherLinkFriendsScreen.this.runFriendAction(
                    NetherLinkFriendsScreen.this.service.accept(row.request.profileId()),
                    "netherlink.friends.accepted"
                );
            }
        }

        private void declineSelected() {
            if (this.list.getSelected() instanceof RequestRow row) {
                CompletableFuture<LinkFriendActionOutcome> action = row.request.relationship() == LinkFriendRelationship.OUTGOING
                    ? NetherLinkFriendsScreen.this.service.revoke(row.request.profileId())
                    : NetherLinkFriendsScreen.this.service.decline(row.request.profileId());
                NetherLinkFriendsScreen.this.runFriendAction(action, "netherlink.friends.declined");
            }
        }

        private void updateButtons() {
            Row selected = this.list.getSelected();
            this.acceptButton.active = selected instanceof RequestRow row && row.request.relationship() == LinkFriendRelationship.INCOMING;
            this.declineButton.active = selected instanceof RequestRow;
            this.declineButton.setMessage(
                selected instanceof RequestRow row && row.request.relationship() == LinkFriendRelationship.OUTGOING
                    ? Component.translatable("netherlink.friends.revoke")
                    : Component.translatable("netherlink.friends.decline")
            );
        }
    }



    private static final class SelectionList extends ObjectSelectionList<Row> {
        private final Consumer<Row> selectionChanged;
        private final Consumer<Row> activated;

        private SelectionList(Minecraft minecraft, Consumer<Row> selectionChanged, Consumer<Row> activated) {
            super(minecraft, 0, 0, 0, LIST_ROW_HEIGHT);
            this.selectionChanged = selectionChanged;
            this.activated = activated;
        }

        private void setRows(List<Row> rows) {
            rows.forEach(row -> row.attach(this));
            this.replaceEntries(List.copyOf(rows));
            this.selectionChanged.accept(null);
        }

        private int top() {
            return this.getY();
        }

        @Override
        public void setSelected(@Nullable Row row) {
            super.setSelected(row);
            this.selectionChanged.accept(row);
        }

        @Override
        public int getRowWidth() {
            return Math.clamp(this.width - 32, 220, 400);
        }

        private void activate(Row row) {
            this.activated.accept(row);
        }
    }

    private abstract static class Row extends ObjectSelectionList.Entry<Row> {
        private SelectionList owner;

        private void attach(SelectionList owner) {
            this.owner = owner;
        }

        protected abstract Component title();

        protected abstract Component description();

        protected int textOffset() {
            return 0;
        }

        protected void renderDecoration(GuiGraphics graphics, int left, int top, int width, int height) {
        }

        @Override
        public void render(@NotNull GuiGraphics graphics, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float partialTick) {
            Minecraft minecraft = Minecraft.getInstance();
            int textX = left + 4 + this.textOffset();
            this.renderDecoration(graphics, left, top, width, height);
            graphics.drawString(minecraft.font, this.title(), textX, top + 3, -1);
            graphics.drawString(minecraft.font, this.description(), textX, top + 17, 0xFFAAAAAA);
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            this.owner.setSelected(this);
            return true;
        }

        @Override
        public @NotNull Component getNarration() {
            return Component.empty().append(this.title()).append(Component.literal(". ")).append(this.description());
        }

    }

    private static final class SelfPresenceRow extends Row {
        private final String name;
        private final List<ClientFriendService.Instance> instances;
        private final Supplier<PlayerSkin> skin;

        private SelfPresenceRow(UUID profileId, String name, List<ClientFriendService.Instance> instances) {
            this.name = name;
            this.instances = List.copyOf(instances);
            this.skin = Minecraft.getInstance().getSkinManager().lookupInsecure(new GameProfile(profileId, name));
        }

        @Override
        protected int textOffset() {
            return 28;
        }

        @Override
        protected void renderDecoration(GuiGraphics graphics, int left, int top, int width, int height) {
            PlayerFaceRenderer.draw(
                graphics,
                this.skin.get(),
                left + 4,
                top + (height - 24) / 2,
                24
            );
        }

        @Override
        protected Component title() {
            return selfPresenceTitle(this.name);
        }

        @Override
        protected Component description() {
            // ClassFront：不再显示实例数量，改写成「离线 / 正在玩其他Minecraft整合包 / ClassFront…」。
            return FriendPresenceLabel.describe(this.instances);
        }
    }
    private static final class FriendRow extends Row {
        private final ClientFriendService.Friend friend;
        private final Supplier<PlayerSkin> skin;

        private FriendRow(ClientFriendService.Friend friend) {
            this.friend = friend;
            this.skin = Minecraft.getInstance().getSkinManager().lookupInsecure(new GameProfile(friend.profileId(), friend.name()));
        }

        @Override
        protected int textOffset() {
            return 28;
        }

        @Override
        protected void renderDecoration(GuiGraphics graphics, int left, int top, int width, int height) {
            PlayerFaceRenderer.draw(
                graphics,
                this.skin.get(),
                left + 4,
                top + (height - 24) / 2,
                24
            );
        }

        @Override
        protected Component title() {
            return Component.literal(this.friend.name());
        }

        @Override
        protected Component description() {
            // ClassFront：不再显示实例数量，改写成「离线 / 正在玩其他Minecraft整合包 / ClassFront…」。
            return FriendPresenceLabel.describe(this.friend.instances());
        }
    }

    private static final class RequestRow extends Row {
        private final ClientFriendService.Request request;
        private final Supplier<PlayerSkin> skin;

        private RequestRow(ClientFriendService.Request request) {
            this.request = request;
            this.skin = Minecraft.getInstance().getSkinManager().lookupInsecure(new GameProfile(request.profileId(), request.name()));
        }

        @Override
        protected int textOffset() {
            return 28;
        }

        @Override
        protected void renderDecoration(GuiGraphics graphics, int left, int top, int width, int height) {
            PlayerFaceRenderer.draw(
                graphics,
                this.skin.get(),
                left + 4,
                top + (height - 24) / 2,
                24
            );
        }

        @Override
        protected Component title() {
            return Component.literal(this.request.name());
        }

        @Override
        protected Component description() {
            return Component.translatable(this.request.relationship() == LinkFriendRelationship.INCOMING
                ? "netherlink.friends.relation.incoming"
                : "netherlink.friends.relation.outgoing");
        }
    }

    private static Component selfPresenceTitle(String name) {
        return Component.empty()
            .append(Component.literal(name))
            .append(Component.literal(" "))
            .append(Component.translatable("netherlink.friends.self.instances.marker").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
    }
    private static Component actionResultText(LinkFriendActionResult result) {
        return switch (result) {
            case SERVICE_NOT_AVAILABLE -> Component.translatable("netherlink.failure.service_unavailable");
            case TOO_MANY_REQUESTS -> Component.translatable("netherlink.failure.rate_limited");
            case FORBIDDEN -> Component.translatable("netherlink.failure.forbidden");
            case UNKNOWN_PROFILE -> Component.translatable("netherlink.failure.profile_not_found");
            case ERROR, SUCCESS -> Component.translatable("netherlink.failure.unknown", result.name());
        };
    }

    static Component failureText(LinkFailure failure) {
        String key = switch (failure.code()) {
            case UNAUTHORIZED -> "netherlink.failure.unauthorized";
            case SERVICE_UNAVAILABLE -> "netherlink.failure.service_unavailable";
            case RATE_LIMITED -> "netherlink.failure.rate_limited";
            case FORBIDDEN -> "netherlink.failure.forbidden";
            case PROFILE_NOT_FOUND -> "netherlink.failure.profile_not_found";
            case ALREADY_FRIENDS -> "netherlink.failure.already_friends";
            case REQUEST_NOT_FOUND -> "netherlink.failure.request_not_found";
            case TARGET_UNAVAILABLE -> "netherlink.failure.target_unavailable";
            case TARGET_NOT_JOINABLE -> "netherlink.failure.target_not_joinable";
            case NOT_FRIENDS -> "netherlink.failure.not_friends";
            case INVALID_SESSION -> "netherlink.failure.invalid_session";
            case CONNECTION_LIMIT -> "netherlink.failure.connection_limit";
            case NETWORK -> "netherlink.failure.network";
            case TIMEOUT -> "netherlink.failure.timeout";
            case CANCELLED -> "netherlink.failure.cancelled";
            case INTERNAL -> "netherlink.failure.internal";
            case UNKNOWN -> null;
        };
        return key != null
            ? Component.translatable(key)
            : Component.translatable("netherlink.failure.unknown", failure.message());
    }
}
