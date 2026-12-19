import 'package:flutter/material.dart';

/// Compact Cardboard input settings hosted in the spatial side window.
class VrControllerSettingsPanel extends StatelessWidget {
  const VrControllerSettingsPanel({
    required this.mapping,
    required this.actionLabels,
    required this.availableKeys,
    required this.keyLabels,
    required this.onChanged,
    required this.onReset,
    required this.gazeDwellEnabled,
    required this.onGazeDwellChanged,
    required this.scrollController,
    super.key,
  });

  final Map<String, int> mapping;
  final Map<String, String> actionLabels;
  final List<int> availableKeys;
  final Map<int, String> keyLabels;
  final ValueChanged<MapEntry<String, int>> onChanged;
  final VoidCallback onReset;
  final bool gazeDwellEnabled;
  final ValueChanged<bool> onGazeDwellChanged;
  final ScrollController scrollController;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final actions = actionLabels.entries.toList(growable: false);

    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 4, 10, 4),
          child: Row(
            children: [
              Icon(Icons.gamepad_rounded, color: scheme.primary, size: 19),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  '手柄与注视',
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.titleSmall?.copyWith(
                        fontWeight: FontWeight.w700,
                      ),
                ),
              ),
              TextButton.icon(
                onPressed: onReset,
                icon: const Icon(Icons.restart_alt_rounded, size: 17),
                label: const Text('恢复按键'),
                style: TextButton.styleFrom(
                  minimumSize: const Size(48, 44),
                  padding: const EdgeInsets.symmetric(horizontal: 8),
                  visualDensity: VisualDensity.compact,
                ),
              ),
            ],
          ),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 0, 12, 7),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Text(
                '确认方式',
                style: Theme.of(context).textTheme.labelMedium?.copyWith(
                      fontWeight: FontWeight.w700,
                    ),
              ),
              const SizedBox(height: 4),
              SegmentedButton<bool>(
                showSelectedIcon: false,
                segments: const [
                  ButtonSegment(
                    value: false,
                    icon: Icon(Icons.gamepad_rounded, size: 16),
                    label: Text('手柄确认'),
                  ),
                  ButtonSegment(
                    value: true,
                    icon: Icon(Icons.visibility_rounded, size: 16),
                    label: Text('注视停留'),
                  ),
                ],
                selected: {gazeDwellEnabled},
                onSelectionChanged: (selection) =>
                    onGazeDwellChanged(selection.single),
                style: ButtonStyle(
                  visualDensity: VisualDensity.compact,
                  textStyle: WidgetStatePropertyAll(
                    Theme.of(context).textTheme.labelSmall,
                  ),
                ),
              ),
              const SizedBox(height: 4),
              Text(
                gazeDwellEnabled
                    ? '看住按钮约 1.25 秒即可确认。手柄 A / 中键仍可确认。'
                    : '注视不会自动触发。将准星对准按钮，按 A / 中键确认。上下方向键翻动列表。',
                style: Theme.of(context).textTheme.labelSmall?.copyWith(
                      color: scheme.onSurfaceVariant,
                      height: 1.2,
                    ),
              ),
              const SizedBox(height: 3),
              Text(
                'A / 中键固定为准星确认，不参与改键。列表翻页键默认是上下方向键，可在下方重新分配。修改后立即保存。',
                style: Theme.of(context).textTheme.labelSmall?.copyWith(
                      color: scheme.onSurfaceVariant,
                      height: 1.2,
                    ),
              ),
            ],
          ),
        ),
        Expanded(
          child: ListView.separated(
            controller: scrollController,
            padding: const EdgeInsets.fromLTRB(8, 2, 8, 10),
            itemCount: actions.length,
            separatorBuilder: (context, index) => const SizedBox(height: 4),
            itemBuilder: (context, index) {
              final action = actions[index];
              final selectedKey = mapping[action.key];
              final selectedValue = availableKeys.contains(selectedKey)
                  ? selectedKey
                  : null;
              final occupiedByOthers = mapping.entries
                  .where((entry) => entry.key != action.key)
                  .map((entry) => entry.value)
                  .toSet();

              return _BindingEditor(
                key: ValueKey(action.key),
                actionLabel: action.value,
                selectedKey: selectedValue,
                availableKeys: availableKeys,
                keyLabels: keyLabels,
                occupiedKeys: occupiedByOthers,
                onChanged: (keyCode) =>
                    onChanged(MapEntry(action.key, keyCode)),
              );
            },
          ),
        ),
      ],
    );
  }
}

/// Expand choices inside the panel so a root-overlay dropdown cannot be clipped
/// out of the right-hand atlas crop in Cardboard.
class _BindingEditor extends StatefulWidget {
  const _BindingEditor({
    required this.actionLabel,
    required this.selectedKey,
    required this.availableKeys,
    required this.keyLabels,
    required this.occupiedKeys,
    required this.onChanged,
    super.key,
  });

  final String actionLabel;
  final int? selectedKey;
  final List<int> availableKeys;
  final Map<int, String> keyLabels;
  final Set<int> occupiedKeys;
  final ValueChanged<int> onChanged;

  @override
  State<_BindingEditor> createState() => _BindingEditorState();
}

class _BindingEditorState extends State<_BindingEditor> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final selectedLabel = widget.keyLabels[widget.selectedKey] ?? '选择按键';
    return Material(
      color: scheme.surfaceContainerLow,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(
          color: scheme.outlineVariant.withValues(alpha: 0.55),
        ),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(
            label: '${widget.actionLabel}，当前按键 $selectedLabel',
            child: InkWell(
              onTap: () => setState(() => _expanded = !_expanded),
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: 48),
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(11, 7, 8, 7),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          widget.actionLabel,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: Theme.of(context).textTheme.labelMedium,
                        ),
                      ),
                      const SizedBox(width: 6),
                      Text(
                        selectedLabel,
                        style: Theme.of(context).textTheme.labelMedium?.copyWith(
                              color: scheme.primary,
                              fontWeight: FontWeight.w700,
                            ),
                      ),
                      const SizedBox(width: 3),
                      Icon(
                        _expanded ? Icons.expand_less : Icons.expand_more,
                        size: 20,
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
          if (_expanded)
            Padding(
              padding: const EdgeInsets.fromLTRB(10, 0, 10, 8),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    '灰色按键已用于其他操作',
                    style: Theme.of(context).textTheme.labelSmall?.copyWith(
                          color: scheme.onSurfaceVariant,
                        ),
                  ),
                  Wrap(
                    spacing: 5,
                    children: [
                      for (final keyCode in widget.availableKeys)
                        ChoiceChip(
                          label: Text(widget.keyLabels[keyCode] ?? '$keyCode'),
                          selected: keyCode == widget.selectedKey,
                          onSelected: widget.occupiedKeys.contains(keyCode)
                              ? null
                              : (_) {
                                  setState(() => _expanded = false);
                                  if (keyCode != widget.selectedKey) {
                                    widget.onChanged(keyCode);
                                  }
                                },
                        ),
                    ],
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}
