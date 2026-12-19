import 'dart:async';
import 'dart:io' show Platform;

import 'package:PiliPlus/common/style.dart';
import 'package:PiliPlus/common/widgets/custom_height_widget.dart';
import 'package:PiliPlus/common/widgets/image/network_img_layer.dart';
import 'package:PiliPlus/common/widgets/scroll_physics.dart' show tabBarView;
import 'package:PiliPlus/pages/common/common_page.dart';
import 'package:PiliPlus/pages/home/controller.dart';
import 'package:PiliPlus/pages/home/home_preview_scope.dart';
import 'package:PiliPlus/pages/main/controller.dart';
import 'package:PiliPlus/pages/mine/controller.dart';
import 'package:PiliPlus/models/common/home_tab_type.dart';
import 'package:PiliPlus/common/widgets/route_aware_mixin.dart' show routeObserver;
import 'package:PiliPlus/pages/vr/vr_controller_settings.dart';
import 'package:PiliPlus/pages/vr/vr_spatial_workspace.dart';
import 'package:PiliPlus/services/vr/cardboard_vr_service.dart';
import 'package:PiliPlus/services/ui_translate/ui_translate_service.dart';
import 'package:PiliPlus/utils/extension/get_ext.dart';
import 'package:PiliPlus/utils/extension/size_ext.dart';
import 'package:PiliPlus/utils/feed_back.dart';
import 'package:PiliPlus/utils/storage_pref.dart';
import 'package:get/get.dart';
import 'package:get/get_navigation/src/routes/default_route.dart'
    show GetPageRoute;
import 'package:flutter/services.dart';
import 'package:flutter_smart_dialog/flutter_smart_dialog.dart';
import 'package:material_design_icons_flutter/material_design_icons_flutter.dart';
import 'package:material_ui/material_ui.dart';

class HomePage extends StatefulWidget {
  const HomePage({super.key, this.preview = false});

  final bool preview;

  @override
  State<HomePage> createState() => _HomePageState();
}

class _HomePageState extends CommonPageState<HomePage>
    with AutomaticKeepAliveClientMixin {
  late ColorScheme _colorScheme;
  final _homeController = Get.putOrFind(HomeController.new);
  final _mainController = Get.find<MainController>();
  bool _isVrHomeRouteOpen = false;

  @override
  bool get needsCorrection => _homeController.hideTopBar;

  @override
  bool get wantKeepAlive => true;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _colorScheme = ColorScheme.of(context);
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    if (_isVrHomeRouteOpen) return const SizedBox.expand();
    return HomePreviewScope(
      enabled: widget.preview,
      child: _buildHomePageBody(context, showVrEntry: Platform.isAndroid),
    );
  }

  Widget _buildHomePageBody(
    BuildContext context, {
    required bool showVrEntry,
    bool showAppBar = true,
    bool showTabs = true,
    bool trackScroll = true,
  }) {
    Widget tabBar;
    if (_homeController.tabs.length > 1) {
      tabBar = Padding(
        padding: const EdgeInsets.only(top: 4),
        child: SizedBox(
          height: 42,
          width: double.infinity,
          child: TabBar(
            controller: _homeController.tabController,
            tabs: _homeController.tabs
                .map(
                  (e) => Obx(() {
                    UiTranslateService.to.revision.value;
                    return Tab(text: UiTranslateService.txTight(e.label));
                  }),
                )
                .toList(),
            isScrollable: true,
            dividerColor: Colors.transparent,
            dividerHeight: 0,
            splashBorderRadius: Style.mdRadius,
            tabAlignment: TabAlignment.center,
            onTap: (_) {
              feedBack();
              if (!_homeController.tabController.indexIsChanging) {
                if (Pref.enableCurrentPageRefresh) {
                  _homeController.toTopAndRefresh();
                } else {
                  _homeController.animateToTop();
                }
              }
            },
          ),
        ),
      );
      if (_homeController.hideTopBar &&
          _mainController.barHideType == .instant) {
        tabBar = Material(
          color: _colorScheme.surface,
          child: tabBar,
        );
      }
    } else {
      tabBar = const SizedBox(height: 6);
    }
    final hasTopAppBar = showAppBar &&
        !_mainController.useSideBar &&
        MediaQuery.sizeOf(context).isPortrait;
    if (showVrEntry && !hasTopAppBar) {
      tabBar = SizedBox(
        height: 42,
        child: Row(
          children: [
            Expanded(child: tabBar),
            IconButton(
              tooltip: uiTx('进入 Cardboard 空间模式'),
              onPressed: () => unawaited(_openCardboardHome()),
              icon: const Icon(Icons.view_in_ar_rounded),
            ),
          ],
        ),
      );
    }
    return Column(
      children: [
        if (hasTopAppBar)
          customAppBar(context, showVrEntry: showVrEntry),
        if (showTabs) tabBar,
        Expanded(
          child: _buildHomeTabView(trackScroll: trackScroll),
        ),
      ],
    );
  }

  Widget _buildHomeTabView({required bool trackScroll}) {
    if (_homeController.tabs.isEmpty) {
      return const Center(child: Text('请在设置中添加首页栏目'));
    }
    final content = tabBarView(
      controller: _homeController.tabController,
      children: _homeController.tabs.map((e) => e.page).toList(),
    );
    return trackScroll ? onBuild(content) : content;
  }

  Widget customAppBar(
    BuildContext context, {
    required bool showVrEntry,
  }) {
    const padding = EdgeInsets.fromLTRB(14, 6, 14, 0);
    final child = Row(
      children: [
        searchBar(),
        const SizedBox(width: 4),
        if (showVrEntry)
          IconButton(
            tooltip: '进入 Cardboard 空间模式',
            onPressed: () => unawaited(_openCardboardHome()),
            icon: const Icon(Icons.view_in_ar_rounded),
          ),
        msgBadge(_mainController),
        const SizedBox(width: 8),
        userAvatar(colorScheme: _colorScheme, mainController: _mainController),
      ],
    );
    if (_homeController.hideTopBar) {
      if (_mainController.barOffset case final barOffset?) {
        return Obx(
          () {
            final offset = barOffset.value;
            return CustomHeightWidget(
              offset: Offset(0, -offset),
              height: Style.topBarHeight - offset,
              child: Padding(
                padding: padding,
                child: child,
              ),
            );
          },
        );
      }
      if (_homeController.showTopBar case final showTopBar?) {
        return Obx(() {
          final showSearchBar = showTopBar.value;
          return AnimatedOpacity(
            opacity: showSearchBar ? 1 : 0,
            duration: const Duration(milliseconds: 300),
            child: AnimatedContainer(
              curve: Curves.easeInOutCubicEmphasized,
              duration: const Duration(milliseconds: 500),
              height: showSearchBar ? Style.topBarHeight : 0,
              padding: padding,
              child: child,
            ),
          );
        });
      }
    }
    return Container(
      height: Style.topBarHeight,
      padding: padding,
      child: child,
    );
  }

  Future<void> _openCardboardHome() async {
    if (!Platform.isAndroid || _isVrHomeRouteOpen) return;
    final homePanel = _buildHomePageBody(
      context,
      showVrEntry: false,
      showAppBar: false,
      showTabs: false,
      trackScroll: false,
    );
    setState(() => _isVrHomeRouteOpen = true);
    try {
      await WidgetsBinding.instance.endOfFrame;
      if (!mounted) return;
      await Get.to<void>(
        () => _VrHomeRoute(
          homeController: _homeController,
          mainController: _mainController,
          homePanel: homePanel,
        ),
        routeName: '/vrHome',
        transition: Transition.noTransition,
        duration: Duration.zero,
      );
    } finally {
      // Let the popped route detach its feed before restoring the same controllers.
      await WidgetsBinding.instance.endOfFrame;
      if (mounted) setState(() => _isVrHomeRouteOpen = false);
    }
  }

  Widget searchBar() {
    const borderRadius = BorderRadius.all(Radius.circular(25));
    return Expanded(
      child: SizedBox(
        height: 44,
        child: Material(
          borderRadius: borderRadius,
          color: _colorScheme.onSecondaryContainer.withValues(alpha: 0.05),
          child: InkWell(
            borderRadius: borderRadius,
            splashColor: _colorScheme.primaryContainer.withValues(
              alpha: 0.3,
            ),
            onTap: () => Get.toNamed(
              '/search',
              parameters: _homeController.enableSearchWord
                  ? {'hintText': _homeController.defaultSearch.value}
                  : null,
            ),
            child: Row(
              children: [
                const SizedBox(width: 14),
                Icon(
                  Icons.search_outlined,
                  color: _colorScheme.onSecondaryContainer,
                  semanticLabel: uiTx('搜索'),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Obx(
                    () => Text(
                      _homeController.defaultSearch.value,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(color: _colorScheme.outline),
                    ),
                  ),
                ),
                const SizedBox(width: 5),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _VrHomeRoute extends StatefulWidget {
  const _VrHomeRoute({
    required this.homeController,
    required this.mainController,
    required this.homePanel,
  });

  final HomeController homeController;
  final MainController mainController;
  final Widget homePanel;

  @override
  State<_VrHomeRoute> createState() => _VrHomeRouteState();
}

class _VrHomeRouteState extends State<_VrHomeRoute> with RouteAware {
  final _vrService = CardboardVrService.instance;
  final _settingsScrollController = ScrollController();
  GetPageRoute<dynamic>? _observedRoute;
  Future<void>? _entryFuture;
  Future<void>? _exitFuture;
  late VrVisiblePanelRectsChanged _panelReporter;
  int _panelReporterEpoch = 0;
  bool _didEnter = false;
  bool _popping = false;
  bool _ownsSession = true;
  bool _showControllerSettings = false;
  bool _settingsBusy = false;

  @override
  void initState() {
    super.initState();
    _refreshPanelReporter();
    _bindHomeActions();
    _vrService.homeSessionActive = true;
    _vrService.isActive.addListener(_onSessionChanged);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || _popping || !_ownsSession) return;
      _entryFuture = _startCardboard();
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final route = ModalRoute.of(context);
    if (route is GetPageRoute && !identical(route, _observedRoute)) {
      routeObserver.unsubscribe(this);
      _observedRoute = route;
      routeObserver.subscribe(this, route);
    }
  }

  void _bindHomeActions() {
    _vrService.bindActions(this, {
      'back': _handleHomeBack,
      'recenter': _vrService.recenter,
      'seekBack': () => _stepHomeTab(-1),
      'seekForward': () => _stepHomeTab(1),
      'scrollDiscussionUp': () => _scrollHome(down: false),
      'scrollDiscussionDown': () => _scrollHome(down: true),
      'showControllerSettings': _toggleControllerSettings,
    });
  }

  Future<void> _startCardboard() async {
    try {
      await _vrService.enter();
      if (!mounted || _popping || !_ownsSession) {
        _vrService.homeSessionActive = false;
        await _vrService.exit();
        return;
      }
      if (_vrService.cinemaMode.value) await _vrService.toggleCinema();
      _didEnter = true;
      if (ModalRoute.of(context)?.isCurrent != true &&
          Get.currentRoute != '/videoV') {
        _ownsSession = false;
        _vrService.homeSessionActive = false;
        await _vrService.exit();
      }
    } on PlatformException catch (error) {
      _vrService.homeSessionActive = false;
      if (!mounted || _popping) return;
      SmartDialog.showToast(
        uiTx('无法启动 Cardboard 空间模式：${error.message ?? error.code}'),
      );
      unawaited(_exitVrHome());
    } catch (error) {
      _vrService.homeSessionActive = false;
      if (!mounted || _popping) return;
      SmartDialog.showToast(uiTx('无法启动 Cardboard 空间模式：$error'));
      unawaited(_exitVrHome());
    }
  }

  @override
  void didPushNext() {
    super.didPushNext();
    _vrService.unbindActions(this);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      if (Get.currentRoute != '/videoV') {
        _ownsSession = false;
        _vrService.homeSessionActive = false;
        unawaited(_stopCardboard());
      }
    });
  }

  Future<void> _exitVrHome() async {
    if (_popping) return;
    setState(() => _popping = true);
    await _stopCardboard();
    if (!mounted) return;
    if (ModalRoute.of(context)?.isCurrent == true) {
      Navigator.of(context).pop();
    } else {
      _popping = false;
    }
  }

  Future<void> _handleHomeBack() async {
    if (SmartDialog.checkExist()) {
      SmartDialog.dismiss();
      return;
    }
    if (_showControllerSettings) {
      _toggleControllerSettings();
      return;
    }
    await _exitVrHome();
  }

  Future<void> _exitTo(VoidCallback afterExit) async {
    if (_popping) return;
    setState(() => _popping = true);
    await _stopCardboard();
    if (!mounted) return;
    if (ModalRoute.of(context)?.isCurrent != true) {
      _popping = false;
      return;
    }
    Navigator.of(context).pop();
    WidgetsBinding.instance.addPostFrameCallback((_) => afterExit());
  }

  Future<void> _stopCardboard() => _exitFuture ??= _stopCardboardOnce();

  Future<void> _stopCardboardOnce() async {
    _ownsSession = false;
    _vrService.homeSessionActive = false;
    await _entryFuture;
    if (!_vrService.isActive.value) return;
    try {
      await _vrService.exit();
    } catch (error) {
      if (mounted) SmartDialog.showToast(uiTx('退出空间模式失败：$error'));
    }
  }

  void _onSessionChanged() {
    if (!_vrService.isActive.value) {
      WidgetsBinding.instance.addPostFrameCallback((_) => _popIfExited());
    }
  }

  void _refreshPanelReporter() {
    final epoch = ++_panelReporterEpoch;
    _panelReporter = (panels) {
      if (mounted &&
          epoch == _panelReporterEpoch &&
          _ownsSession &&
          !_popping &&
          ModalRoute.of(context)?.isCurrent == true) {
        unawaited(_vrService.updateVisiblePanels(panels));
      }
    };
  }

  void _popIfExited() {
    if ((!_didEnter && _ownsSession) ||
        _vrService.isActive.value ||
        _popping ||
        !mounted ||
        ModalRoute.of(context)?.isCurrent != true) {
      return;
    }
    _popping = true;
    _vrService.homeSessionActive = false;
    Navigator.of(context).pop();
  }

  @override
  void didPopNext() {
    super.didPopNext();
    if (_ownsSession && _vrService.isActive.value) {
      if (_vrService.cinemaMode.value) {
        unawaited(_vrService.toggleCinema());
      }
      _bindHomeActions();
      // A new reporter refreshes native crops without remounting the feed.
      setState(_refreshPanelReporter);
      return;
    }
    _popIfExited();
  }

  @override
  void dispose() {
    routeObserver.unsubscribe(this);
    _vrService.isActive.removeListener(_onSessionChanged);
    _vrService.homeSessionActive = false;
    _vrService.unbindActions(this);
    unawaited(_stopCardboard());
    _settingsScrollController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<bool>(
      valueListenable: _vrService.isActive,
      builder: (context, isActive, _) {
        if (!isActive && _didEnter) {
          WidgetsBinding.instance.addPostFrameCallback((_) => _popIfExited());
        }
        return PopScope(
          canPop: _popping,
          onPopInvokedWithResult: (didPop, _) {
            if (!didPop) unawaited(_handleHomeBack());
          },
          child: IgnorePointer(
            ignoring: _popping,
            child: isActive
                ? HomePreviewScope(
                    enabled: true,
                    child: VrSpatialWorkspace(
                      home: widget.homePanel,
                      video: const SizedBox.shrink(),
                      details: Builder(builder: _buildAccountPanel),
                      comments: Builder(builder: _buildHomeSidePanel),
                      controls: Builder(builder: _buildHomeStatusPanel),
                      dock: Builder(builder: _buildHomeDock),
                      hasVideo: false,
                      cinemaMode: false,
                      onVisiblePanelRectsChanged: _panelReporter,
                    ),
                  )
                : const ColoredBox(color: Colors.black),
          ),
        );
      },
    );
  }

  Widget _buildAccountPanel(BuildContext context) {
    final scheme = ColorScheme.of(context);
    final account = widget.mainController.accountService;
    return Padding(
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text('账号', style: Theme.of(context).textTheme.titleMedium),
          const SizedBox(height: 16),
          Center(
            child: Obx(
              () => account.isLogin.value
                  ? ClipOval(
                      child: NetworkImgLayer(
                        type: .avatar,
                        width: 76,
                        height: 76,
                        src: account.face.value,
                      ),
                    )
                  : CircleAvatar(
                      radius: 38,
                      backgroundColor: scheme.secondaryContainer,
                      child: Icon(
                        Icons.person_outline_rounded,
                        color: scheme.onSecondaryContainer,
                        size: 34,
                      ),
                    ),
            ),
          ),
          const SizedBox(height: 12),
          Obx(
            () => Text(
              account.isLogin.value ? '已登录' : '登录哔哩哔哩账号',
              textAlign: TextAlign.center,
              style: Theme.of(context).textTheme.titleSmall,
            ),
          ),
          const SizedBox(height: 18),
          FilledButton.tonalIcon(
            onPressed: () => unawaited(
              _exitTo(widget.mainController.toMinePage),
            ),
            icon: const Icon(Icons.person_rounded),
            label: const Text('我的'),
          ),
          const SizedBox(height: 8),
          Obx(
            () => account.isLogin.value
                ? FilledButton.tonalIcon(
                    onPressed: () => unawaited(
                      _exitTo(() {
                        widget.mainController
                          ..clearUnreadMsg()
                          ..lastCheckUnreadAt =
                              DateTime.now().millisecondsSinceEpoch;
                        Get.toNamed('/whisper');
                      }),
                    ),
                    icon: Badge(
                      isLabelVisible:
                          widget.mainController.msgUnReadCount.value != null,
                      label: widget.mainController.msgUnReadCount.value == null
                          ? null
                          : Text(widget.mainController.msgUnReadCount.value!),
                      child: const Icon(Icons.notifications_none_rounded),
                    ),
                    label: const Text('消息'),
                  )
                : const SizedBox.shrink(),
          ),
          const SizedBox(height: 10),
          Text(
            '账号、消息和搜索会切换到手机界面。',
            textAlign: TextAlign.center,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(
                  color: scheme.onSurfaceVariant,
                ),
          ),
          const Spacer(),
          FilledButton.tonalIcon(
            onPressed: () => unawaited(
              _exitTo(() {
                Get.toNamed(
                  '/search',
                  parameters: widget.homeController.enableSearchWord
                      ? {'hintText': widget.homeController.defaultSearch.value}
                      : null,
                );
              }),
            ),
            icon: const Icon(Icons.search_rounded),
            label: const Text('搜索'),
          ),
        ],
      ),
    );
  }

  Widget _buildHomeSidePanel(BuildContext context) {
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 12, 12, 4),
          child: SegmentedButton<bool>(
            showSelectedIcon: false,
            segments: const [
              ButtonSegment(
                value: false,
                icon: Icon(Icons.grid_view_rounded),
                label: Text('栏目'),
              ),
              ButtonSegment(
                value: true,
                icon: Icon(Icons.gamepad_rounded),
                label: Text('操控'),
              ),
            ],
            selected: {_showControllerSettings},
            onSelectionChanged: (selection) {
              setState(() => _showControllerSettings = selection.single);
              unawaited(_vrService.blockPendingGaze());
            },
          ),
        ),
        Expanded(
          child: _showControllerSettings
              ? _buildHomeControllerSettings()
              : _buildHomeCategoryPanel(context),
        ),
      ],
    );
  }

  void _toggleControllerSettings() {
    if (!mounted || _popping) return;
    setState(() => _showControllerSettings = !_showControllerSettings);
    unawaited(_vrService.blockPendingGaze());
  }

  Widget _buildHomeControllerSettings() {
    return ValueListenableBuilder<bool>(
      valueListenable: _vrService.gazeDwellEnabled,
      builder: (context, gazeDwellEnabled, _) =>
          ValueListenableBuilder<Map<String, int>>(
        valueListenable: _vrService.controllerMapping,
        builder: (context, mapping, _) => IgnorePointer(
          ignoring: _settingsBusy,
          child: VrControllerSettingsPanel(
            mapping: mapping,
            actionLabels: const {
              'seekBack': '上一个首页栏目',
              'seekForward': '下一个首页栏目',
              'scrollDiscussionUp': '列表向上滚动',
              'scrollDiscussionDown': '列表向下滚动',
              'showControllerSettings': '切换栏目 / 操控',
              'recenter': '回正视角',
              'back': '关闭操控 / 退出空间模式',
            },
            availableKeys: CardboardVrService.availableControllerKeys,
            keyLabels: CardboardVrService.controllerKeyLabels,
            onChanged: (entry) => unawaited(
              _updateControllerSettings(
                () => _vrService.setControllerActionKey(entry.key, entry.value),
              ),
            ),
            onReset: () => unawaited(
              _updateControllerSettings(_vrService.resetControllerMapping),
            ),
            gazeDwellEnabled: gazeDwellEnabled,
            onGazeDwellChanged: (enabled) => unawaited(
              _updateControllerSettings(
                () => _vrService.setGazeDwellEnabled(enabled),
              ),
            ),
            scrollController: _settingsScrollController,
          ),
        ),
      ),
    );
  }

  Future<void> _updateControllerSettings(Future<void> Function() update) async {
    if (_settingsBusy) return;
    setState(() => _settingsBusy = true);
    try {
      await update();
    } catch (error) {
      SmartDialog.showToast(uiTx('保存操控设置失败：$error'));
    } finally {
      if (mounted) setState(() => _settingsBusy = false);
    }
  }

  Widget _buildHomeCategoryPanel(BuildContext context) {
    final controller = widget.homeController;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 16, 12, 8),
          child: Text(
            '首页栏目',
            style: Theme.of(context).textTheme.titleMedium,
          ),
        ),
        Expanded(
          child: AnimatedBuilder(
            animation: controller.tabController,
            builder: (context, _) => ListView.builder(
              padding: const EdgeInsets.fromLTRB(8, 0, 8, 12),
              itemCount: controller.tabs.length,
              itemBuilder: (context, index) {
                final tab = controller.tabs[index];
                final selected = controller.tabController.index == index;
                return Padding(
                  padding: const EdgeInsets.symmetric(vertical: 2),
                  child: ListTile(
                    selected: selected,
                    minVerticalPadding: 8,
                    leading: Icon(_homeTabIcon(tab)),
                    title: Text(
                      UiTranslateService.txTight(tab.label),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    onTap: () => _selectHomeTab(index),
                  ),
                );
              },
            ),
          ),
        ),
      ],
    );
  }

  Widget _buildHomeStatusPanel(BuildContext context) {
    final controller = widget.homeController;
    return AnimatedBuilder(
      animation: controller.tabController,
      builder: (context, _) {
        if (controller.tabs.isEmpty) {
          return const Center(child: Text('请在手机界面设置首页栏目'));
        }
        final tab = controller.tabs[controller.tabController.index];
        return Padding(
          padding: const EdgeInsets.symmetric(horizontal: 18),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Row(
                children: [
                  Icon(_homeTabIcon(tab), color: const Color(0xFFFB7299)),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      '${UiTranslateService.txTight(tab.label)} · 首页内容',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.titleSmall,
                    ),
                  ),
                  IconButton.filledTonal(
                    tooltip: '向上滚动',
                    onPressed: () => _scrollHome(down: false),
                    icon: const Icon(Icons.keyboard_arrow_up_rounded),
                  ),
                  const SizedBox(width: 8),
                  IconButton.filledTonal(
                    tooltip: '向下滚动',
                    onPressed: () => _scrollHome(down: true),
                    icon: const Icon(Icons.keyboard_arrow_down_rounded),
                  ),
                  const SizedBox(width: 8),
                  IconButton.filledTonal(
                    tooltip: '刷新当前栏目',
                    onPressed: controller.toTopAndRefresh,
                    icon: const Icon(Icons.refresh_rounded),
                  ),
                ],
              ),
              const SizedBox(height: 10),
              ValueListenableBuilder<bool>(
                valueListenable: _vrService.gazeDwellEnabled,
                builder: (context, dwellEnabled, _) => Text(
                  dwellEnabled
                      ? '注视按钮 1.25 秒确认 · 可在右侧操控窗口关闭'
                      : '准星对准后按 A 确认 · 右侧操控窗口可开启注视停留',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        color: Theme.of(context).colorScheme.onSurfaceVariant,
                      ),
                ),
              ),
            ],
          ),
        );
      },
    );
  }

  Widget _buildHomeDock(BuildContext context) {
    final controller = widget.homeController;
    return AnimatedBuilder(
      animation: controller.tabController,
      builder: (context, _) => Padding(
        padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 8),
        child: Row(
          children: [
            Expanded(
              child: SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Row(
                  children: [
                    for (var index = 0;
                        index < controller.tabs.length;
                        index++)
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 3),
                        child: _VrHomeTabButton(
                          tab: controller.tabs[index],
                          selected: controller.tabController.index == index,
                          onPressed: () => _selectHomeTab(index),
                        ),
                      ),
                  ],
                ),
              ),
            ),
            IconButton.filledTonal(
              tooltip: '回正视角',
              onPressed: _vrService.recenter,
              icon: const Icon(Icons.center_focus_strong_rounded),
            ),
            IconButton.filledTonal(
              tooltip: '退出空间模式',
              onPressed: () => unawaited(_exitVrHome()),
              icon: const Icon(Icons.close_rounded),
            ),
          ],
        ),
      ),
    );
  }

  void _selectHomeTab(int index) {
    if (_popping || index < 0 || index >= widget.homeController.tabs.length) {
      return;
    }
    widget.homeController.tabController.animateTo(index);
    unawaited(_vrService.blockPendingGaze());
  }

  void _stepHomeTab(int step) {
    final controller = widget.homeController;
    if (controller.tabs.isEmpty) return;
    final next = (controller.tabController.index + step)
        .clamp(0, controller.tabs.length - 1)
        .toInt();
    _selectHomeTab(next);
  }

  void _scrollHome({required bool down}) {
    if (_popping ||
        (!_showControllerSettings && widget.homeController.tabs.isEmpty)) {
      return;
    }
    final controller = _showControllerSettings
        ? _settingsScrollController
        : widget.homeController.scrollController;
    if (!controller.hasClients || controller.positions.length != 1) return;
    final position = controller.position;
    final delta = position.viewportDimension * 0.8;
    final target = (position.pixels + (down ? delta : -delta))
        .clamp(position.minScrollExtent, position.maxScrollExtent)
        .toDouble();
    unawaited(
      controller.animateTo(
        target,
        duration: const Duration(milliseconds: 240),
        curve: Curves.easeOutCubic,
      ),
    );
  }
}

IconData _homeTabIcon(HomeTabType tab) => switch (tab) {
  HomeTabType.live => Icons.live_tv_rounded,
  HomeTabType.rcmd => Icons.auto_awesome_rounded,
  HomeTabType.hot => Icons.local_fire_department_rounded,
  HomeTabType.rank => Icons.grid_view_rounded,
  HomeTabType.bangumi => Icons.animation_rounded,
  HomeTabType.cinema => Icons.movie_outlined,
};

class _VrHomeTabButton extends StatelessWidget {
  const _VrHomeTabButton({
    required this.tab,
    required this.selected,
    required this.onPressed,
  });

  final HomeTabType tab;
  final bool selected;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final label = UiTranslateService.txTight(tab.label);
    final content = Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(_homeTabIcon(tab), size: 20),
        const SizedBox(height: 2),
        Text(label, style: const TextStyle(fontSize: 12)),
      ],
    );
    final style = FilledButton.styleFrom(
      minimumSize: const Size(68, 52),
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
    );
    return selected
        ? FilledButton(
            onPressed: onPressed,
            style: style,
            child: content,
          )
        : FilledButton.tonal(
            onPressed: onPressed,
            style: style,
            child: content,
          );
  }
}

Widget userAvatar({
  required ColorScheme colorScheme,
  required MainController mainController,
}) {
  return Semantics(
    label: "我的",
    child: Obx(
      () {
        if (mainController.accountService.isLogin.value) {
          return Stack(
            clipBehavior: .none,
            children: [
              NetworkImgLayer(
                type: .avatar,
                width: 34,
                height: 34,
                src: mainController.accountService.face.value,
              ),
              Positioned.fill(
                child: Material(
                  type: .transparency,
                  child: InkWell(
                    onTap: mainController.toMinePage,
                    splashColor: colorScheme.primaryContainer.withValues(
                      alpha: 0.3,
                    ),
                    customBorder: const CircleBorder(),
                  ),
                ),
              ),
              Positioned(
                right: -4,
                bottom: -4,
                child: Obx(
                  () => MineController.anonymity.value
                      ? IgnorePointer(
                          child: Container(
                            padding: const .all(2),
                            decoration: BoxDecoration(
                              shape: .circle,
                              color: colorScheme.secondaryContainer,
                            ),
                            child: Icon(
                              size: 14,
                              MdiIcons.incognito,
                              color: colorScheme.onSecondaryContainer,
                            ),
                          ),
                        )
                      : const SizedBox.shrink(),
                ),
              ),
            ],
          );
        }
        return SizedBox(
          width: 38,
          height: 38,
          child: IconButton(
            tooltip: uiTx('点击登录'),
            style: IconButton.styleFrom(
              padding: .zero,
              backgroundColor: colorScheme.onInverseSurface,
            ),
            onPressed: mainController.toMinePage,
            icon: Icon(
              Icons.person_rounded,
              size: 22,
              color: colorScheme.primary,
            ),
          ),
        );
      },
    ),
  );
}

Widget msgBadge(MainController mainController) {
  return Obx(
    () {
      if (mainController.accountService.isLogin.value) {
        final count = mainController.msgUnReadCount.value;
        final isNumBadge = mainController.msgBadgeMode == .number;
        return IconButton(
          tooltip: uiTx('消息'),
          onPressed: () {
            mainController
              ..clearUnreadMsg()
              ..lastCheckUnreadAt = DateTime.now().millisecondsSinceEpoch;
            Get.toNamed('/whisper');
          },
          icon: Badge(
            isLabelVisible:
                mainController.msgBadgeMode != .hidden && count != null,
            alignment: isNumBadge
                ? const Alignment(0.0, -0.85)
                : const Alignment(1.0, -0.85),
            label: isNumBadge && count != null ? Text(count) : null,
            child: const Icon(Icons.notifications_none),
          ),
        );
      }
      return const SizedBox.shrink();
    },
  );
}
