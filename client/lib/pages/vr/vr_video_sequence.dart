import 'package:PiliPlus/http/loading_state.dart';
import 'package:PiliPlus/http/search.dart';
import 'package:PiliPlus/models_new/video/video_detail/episode.dart';
import 'package:PiliPlus/pages/video/controller.dart';
import 'package:PiliPlus/pages/video/introduction/local/controller.dart';
import 'package:PiliPlus/pages/video/introduction/pgc/controller.dart';
import 'package:PiliPlus/pages/video/introduction/ugc/controller.dart';
import 'package:PiliPlus/pages/video/related/controller.dart';
import 'package:PiliPlus/utils/id_utils.dart';
import 'package:get/get.dart';

enum VrSequenceResult { changed, boundary, loading, failed, stale }

/// Uses the client's existing episode lists and related-video API.
/// The bounded in-memory history lets a viewer undo a related-video step.
class VrVideoSequence {
  VrVideoSequence({
    required this.video,
    required this.ugc,
    required this.pgc,
    required this.local,
  });

  final VideoDetailController video;
  final UgcIntroController Function() ugc;
  final PgcIntroController Function() pgc;
  final LocalIntroController Function() local;

  final List<BaseEpisodeItem> _back = [];
  final List<BaseEpisodeItem> _forward = [];
  String? _observedKey;
  bool _changingEpisode = false;

  bool get _mayLoadNextPage => video.isPlayAll &&
      (video.args['count'] is! int ||
          video.mediaList.length < (video.args['count'] as int));

  bool get _mayLoadPreviousPage =>
      video.isPlayAll && video.args['isContinuePlaying'] == true;

  String get _currentKey => '${video.bvid}:${video.cid.value}';

  void _synchronizeHistory() {
    final key = _currentKey;
    if (_changingEpisode) return;
    if (_observedKey != null && _observedKey != key) {
      // A card, episode panel or automatic playback changed the video.
      _back.clear();
      _forward.clear();
    }
    _observedKey = key;
  }

  bool get canPrevious {
    _synchronizeHistory();
    if (video.isFileSource) return local().index.value > 0;
    return (video.isUgc && _back.isNotEmpty) ||
        _listTarget(-1) != null ||
        _mayLoadPreviousPage;
  }

  bool get canNext {
    _synchronizeHistory();
    if (video.isFileSource) {
      final controller = local();
      return controller.index.value + 1 < controller.list.length;
    }
    if ((video.isUgc && _forward.isNotEmpty) || _listTarget(1) != null) {
      return true;
    }
    if (_mayLoadNextPage) return true;
    if (!_canUseRelated) return false;
    final related = _registeredRelated;
    if (related == null || related.bvid != video.bvid) return true;
    final state = related.loadingState.value;
    return state is! Success || _firstRelated(related) != null;
  }

  bool get _canUseRelated => video.isUgc && !video.isPlayAll;

  RelatedController? get _registeredRelated =>
      Get.isRegistered<RelatedController>(tag: video.heroTag)
          ? Get.find<RelatedController>(tag: video.heroTag)
          : null;

  List<BaseEpisodeItem> _episodes() {
    if (!video.isUgc) return pgc().currentEpisodes;
    final controller = ugc();
    if (video.isPlayAll) return video.mediaList;
    final detail = controller.videoDetail.value;
    // The old introduction may remain visible while the next video loads.
    if (detail.bvid != video.bvid) return const [];
    final sections = detail.ugcSeason?.sections;
    if (sections == null) return const [];
    return [for (final section in sections) ...?section.episodes];
  }

  BaseEpisodeItem? _listTarget(int direction) {
    if (video.isUgc) {
      final detail = ugc().videoDetail.value;
      if (detail.bvid == video.bvid && (detail.pages?.length ?? 0) > 1) {
        final part = _targetIn(detail.pages!, direction);
        if (part != null) return part;
      }
    }
    final episodes = _episodes();
    return _targetIn(episodes, direction);
  }

  BaseEpisodeItem? _targetIn(List<BaseEpisodeItem> episodes, int direction) {
    var current = episodes.indexWhere((entry) => entry.cid == video.cid.value);
    if (current < 0) {
      current = episodes.indexWhere((entry) => entry.bvid == video.bvid);
    }
    if (current < 0) return null;
    for (var index = current + direction;
        index >= 0 && index < episodes.length;
        index += direction) {
      final entry = episodes[index];
      if (entry.cid == video.cid.value &&
          (entry.bvid == null || entry.bvid == video.bvid)) {
        continue;
      }
      if (entry.cid != null || entry.bvid != null || entry.aid != null) {
        return entry;
      }
    }
    return null;
  }

  BaseEpisodeItem _currentUgc() => BaseEpisodeItem(
        aid: video.aid,
        bvid: video.bvid,
        cid: video.cid.value,
        cover: video.cover.value,
        title: ugc().videoDetail.value.title,
      );

  BaseEpisodeItem? _firstRelated(RelatedController controller) {
    if (controller.loadingState.value case Success(:final response)) {
      if (response == null) return null;
      for (final item in response) {
        if (item.bvid == video.bvid ||
            item.aid == video.aid ||
            item.isLive == true ||
            item.isPugv == true ||
            item.redirectUrl?.isNotEmpty == true ||
            (item.bvid == null && item.aid == null)) {
          continue;
        }
        return BaseEpisodeItem(
          aid: item.aid,
          bvid: item.bvid ?? IdUtils.av2bv(item.aid!),
          cid: item.cid,
          title: item.title,
          cover: item.cover,
        );
      }
    }
    return null;
  }

  Future<VrSequenceResult> step({
    required bool forward,
    required bool Function() isCurrent,
  }) async {
    _synchronizeHistory();
    if (!isCurrent() || video.isClosed) return VrSequenceResult.stale;
    if (video.isQuerying) return VrSequenceResult.loading;
    final originKey = _currentKey;
    if (video.isFileSource) {
      final controller = local();
      final index = controller.index.value + (forward ? 1 : -1);
      if (index < 0 || index >= controller.list.length) {
        return VrSequenceResult.boundary;
      }
      controller.playIndex(index);
      _observedKey = _currentKey;
      return VrSequenceResult.changed;
    }

    final history = forward ? _forward : _back;
    final fromHistory = video.isUgc && history.isNotEmpty;
    if (video.isUgc &&
        !video.isPlayAll &&
        !fromHistory &&
        ugc().videoDetail.value.bvid != video.bvid) {
      return VrSequenceResult.loading;
    }
    BaseEpisodeItem? target = fromHistory
        ? history.last
        : _listTarget(forward ? 1 : -1);
    if (target == null &&
        video.isPlayAll &&
        (forward ? _mayLoadNextPage : _mayLoadPreviousPage)) {
      await video.getMediaList(isLoadPrevious: !forward);
      if (!isCurrent() || video.isClosed || originKey != _currentKey) {
        return VrSequenceResult.stale;
      }
      target = _listTarget(forward ? 1 : -1);
    }
    if (target == null && forward && _canUseRelated) {
      final related = _registeredRelated ??
          Get.put<RelatedController>(
            RelatedController(autoQuery: false),
            tag: video.heroTag,
          );
      if (related == null) return VrSequenceResult.failed;
      if (related.isLoading) return VrSequenceResult.loading;
      if (related.bvid != video.bvid ||
          related.loadingState.value is! Success) {
        related.bvid = video.bvid;
        await related.queryData();
      }
      if (!isCurrent() || video.isClosed || originKey != _currentKey) {
        return VrSequenceResult.stale;
      }
      if (related.loadingState.value is Error) return VrSequenceResult.failed;
      target = _firstRelated(related);
    }
    if (target == null) return VrSequenceResult.boundary;
    if (!isCurrent() || video.isClosed || originKey != _currentKey) {
      return VrSequenceResult.stale;
    }
    // Resolve before calling the upstream controller so a delayed lookup cannot
    // replace a video after this route has been covered or left.
    if (video.isUgc && target.cid == null) {
      final targetBvid = target.bvid ??
          (target.aid == null ? video.bvid : IdUtils.av2bv(target.aid!));
      final cid = await SearchHttp.ab2c(aid: target.aid, bvid: targetBvid);
      if (!isCurrent() || video.isClosed || originKey != _currentKey) {
        return VrSequenceResult.stale;
      }
      if (cid == null) return VrSequenceResult.failed;
      target = BaseEpisodeItem(
        aid: target.aid,
        bvid: targetBvid,
        cid: cid,
        title: target.title,
        cover: target.cover,
      );
    }
    final previous = video.isUgc ? _currentUgc() : null;
    final bool changed;
    _changingEpisode = true;
    try {
      changed = video.isUgc
          ? await ugc().onChangeEpisode(target, manual: true)
          : await pgc().onChangeEpisode(target, manual: true);
    } finally {
      _observedKey = _currentKey;
      _changingEpisode = false;
    }
    if (!changed) return VrSequenceResult.failed;
    if (previous != null) {
      if (fromHistory) history.removeLast();
      if (forward) {
        _back.add(previous);
        if (_back.length > 32) _back.removeAt(0);
        if (!fromHistory) _forward.clear();
      } else {
        _forward.add(previous);
        if (_forward.length > 32) _forward.removeAt(0);
      }
    }
    _observedKey = _currentKey;
    return VrSequenceResult.changed;
  }
}
