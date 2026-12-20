package net.vulkanmod.shaderpack.gui;

import net.vulkanmod.shaderpack.ShaderPackConfig;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Backend-neutral staging state for the shaderpack configuration screen. */
public final class ShaderPackUiModel {
    private static final String PROFILE_PREFIX = "profile.";
    private static final String SCREEN_PREFIX = "screen.";
    private static final Pattern NUMBER = Pattern.compile(
            "[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][-+]?\\d+)?[fFdDuUlL]*");

    private final List<String> profiles;
    private final List<String> screens;
    private final List<Option> options;
    private final Map<String, Set<String>> screenOptions;
    private final Map<String, Map<String, String>> profileValues;
    private final Map<String, String> values;
    private final Map<String, String> extraOptions;
    private final String profile;
    private final String screen;

    private ShaderPackUiModel(List<String> profiles, List<String> screens, List<Option> options,
                              Map<String, Set<String>> screenOptions,
                              Map<String, Map<String, String>> profileValues,
                              Map<String, String> values, Map<String, String> extraOptions,
                              String profile, String screen) {
        this.profiles = List.copyOf(profiles);
        this.screens = List.copyOf(screens);
        this.options = List.copyOf(options);
        this.screenOptions = Map.copyOf(screenOptions);
        this.profileValues = Map.copyOf(profileValues);
        this.values = Map.copyOf(values);
        this.extraOptions = Map.copyOf(extraOptions);
        this.profile = profile;
        this.screen = screen;
    }

    public static ShaderPackUiModel create(Map<String, String> defaults, Map<String, String> properties,
                                           String selectedProfile, String selectedScreen,
                                           Map<String, String> savedOptions) {
        Objects.requireNonNull(defaults, "defaults");
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(savedOptions, "savedOptions");

        List<String> profiles = new ArrayList<>();
        Map<String, Map<String, String>> profileValues = new LinkedHashMap<>();
        List<String> screens = new ArrayList<>();
        Map<String, Set<String>> screenOptions = new LinkedHashMap<>();
        properties.forEach((key, value) -> {
            if (key == null || value == null) {
                return;
            }
            if (key.startsWith(PROFILE_PREFIX) && key.length() > PROFILE_PREFIX.length()) {
                String name = key.substring(PROFILE_PREFIX.length());
                if (!name.isBlank()) {
                    addName(profiles, name);
                    profileValues.put(name, parseProfileAssignments(value));
                }
            }
            if (key.startsWith(SCREEN_PREFIX) && key.length() > SCREEN_PREFIX.length()) {
                String remainder = key.substring(SCREEN_PREFIX.length());
                int dot = remainder.indexOf('.');
                String name = dot < 0 ? remainder : remainder.substring(0, dot);
                if (!name.isBlank()) {
                    addName(screens, name);
                    if (dot > 0 && dot < remainder.length() - 1) {
                        String option = remainder.substring(dot + 1);
                        if (!option.isBlank() && !option.equalsIgnoreCase("columns")) {
                            screenOptions.computeIfAbsent(name, ignored -> new LinkedHashSet<>()).add(option);
                        }
                    }
                }
            }
        });
        profiles.sort(String.CASE_INSENSITIVE_ORDER);
        screens.sort(String.CASE_INSENSITIVE_ORDER);

        List<Option> options = defaults.entrySet().stream()
                .filter(entry -> entry.getKey() != null && !entry.getKey().isBlank()
                        && entry.getValue() != null)
                .map(entry -> new Option(entry.getKey(), entry.getValue(), typeOf(entry.getValue())))
                .sorted(Comparator.comparing(Option::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Map<String, String> values = new LinkedHashMap<>();
        Set<String> explicitOptions = new HashSet<>();
        Map<String, String> extraOptions = new LinkedHashMap<>();
        savedOptions.forEach((name, value) -> {
            if (name == null || name.isBlank() || value == null) {
                return;
            }
            Option option = options.stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
            if (option == null) {
                extraOptions.put(name, value);
            } else if (option.accepts(value)) {
                values.put(name, value);
                explicitOptions.add(name);
            }
        });
        for (Option option : options) {
            values.putIfAbsent(option.name(), option.defaultValue());
        }

        String profile = findName(profiles, selectedProfile);
        String screen = findName(screens, selectedScreen);
        ShaderPackUiModel model = new ShaderPackUiModel(profiles, screens, options, screenOptions, profileValues,
                values, extraOptions, profile, screen);
        if (profile.isEmpty()) {
            return model;
        }
        Map<String, String> profiledValues = new LinkedHashMap<>(values);
        profileValues.get(profile).forEach((name, value) -> {
            Option definition = definition(options, name);
            if (!explicitOptions.contains(name) && definition != null && definition.accepts(value)) {
                profiledValues.put(name, value);
            }
        });
        return new ShaderPackUiModel(profiles, screens, options, screenOptions, profileValues, profiledValues,
                extraOptions, profile, screen);
    }

    public List<String> profiles() {
        return profiles;
    }

    public List<String> screens() {
        return screens;
    }

    public List<Option> options() {
        return options;
    }

    public List<Option> visibleOptions() {
        if (this.screen.isEmpty()) return this.options;
        Set<String> allowed = this.screenOptions.get(this.screen);
        if (allowed == null || allowed.isEmpty()) return this.options;
        return this.options.stream().filter(option -> allowed.contains(option.name())).toList();
    }

    public String profile() {
        return profile;
    }

    public String screen() {
        return screen;
    }

    public String value(String name) {
        return values.get(name);
    }

    public ShaderPackUiModel withOption(String name, String value) {
        Option option = options.stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
        if (option == null || value == null || !option.accepts(value)) {
            return this;
        }
        Map<String, String> updated = new LinkedHashMap<>(values);
        updated.put(name, value);
        return new ShaderPackUiModel(profiles, screens, options, screenOptions, profileValues, updated,
                extraOptions, profile, screen);
    }

    public ShaderPackUiModel cycleBoolean(String name) {
        Option option = options.stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
        if (option == null || option.type() != OptionType.BOOLEAN) {
            return this;
        }
        return withOption(name, Boolean.toString(!Boolean.parseBoolean(values.get(name))));
    }

    public ShaderPackUiModel withProfile(String name) {
        String selected = findName(profiles, name);
        Map<String, String> updated = new LinkedHashMap<>(values);
        for (Map<String, String> assignments : profileValues.values()) {
            assignments.keySet().forEach(option -> {
                Option definition = definition(option);
                if (definition != null) {
                    updated.put(option, definition.defaultValue());
                }
            });
        }
        if (!selected.isEmpty()) {
            profileValues.getOrDefault(selected, Map.of()).forEach((option, value) -> {
                Option definition = definition(option);
                if (definition != null && definition.accepts(value)) {
                    updated.put(option, value);
                }
            });
        }
        return new ShaderPackUiModel(profiles, screens, options, screenOptions, profileValues, updated,
                extraOptions, selected, screen);
    }

    public ShaderPackUiModel withScreen(String name) {
        return new ShaderPackUiModel(profiles, screens, options, screenOptions, profileValues, values,
                extraOptions, profile, findName(screens, name));
    }

    public ShaderPackUiModel cycleProfile() {
        return withProfile(cycleName(profiles, profile));
    }

    public ShaderPackUiModel cycleScreen() {
        return withScreen(cycleName(screens, screen));
    }

    public ShaderPackConfig toConfig(boolean enabled, String pack) {
        Map<String, String> saved = new LinkedHashMap<>(extraOptions);
        saved.putAll(values);
        return new ShaderPackConfig(enabled, Objects.requireNonNull(pack, "pack"), saved, profile, screen);
    }

    private Option definition(String name) {
        return definition(options, name);
    }

    private static Option definition(List<Option> options, String name) {
        return options.stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
    }

    private static Map<String, String> parseProfileAssignments(String value) {
        Map<String, String> assignments = new LinkedHashMap<>();
        for (String assignment : value.trim().split("\\s+")) {
            int separator = assignment.indexOf('=');
            if (separator > 0 && separator < assignment.length() - 1) {
                assignments.putIfAbsent(assignment.substring(0, separator), assignment.substring(separator + 1));
            }
        }
        return Map.copyOf(assignments);
    }

    private static OptionType typeOf(String value) {
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            return OptionType.BOOLEAN;
        }
        return NUMBER.matcher(value).matches() ? OptionType.NUMBER : OptionType.TEXT;
    }

    private static void addName(List<String> names, String name) {
        if (findName(names, name).isEmpty()) {
            names.add(name);
        }
    }

    private static String findName(List<String> names, String selected) {
        if (selected == null) {
            return "";
        }
        for (String name : names) {
            if (name.equals(selected) || name.equalsIgnoreCase(selected)) {
                return name;
            }
        }
        return "";
    }

    private static String cycleName(List<String> names, String selected) {
        if (names.isEmpty()) {
            return "";
        }
        if (selected.isEmpty()) {
            return names.get(0);
        }
        for (int index = 0; index < names.size(); index++) {
            if (names.get(index).equals(selected)) {
                return index + 1 < names.size() ? names.get(index + 1) : "";
            }
        }
        return names.get(0);
    }

    public enum OptionType {
        BOOLEAN,
        NUMBER,
        TEXT
    }

    public record Option(String name, String defaultValue, OptionType type) {
        public Option {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(defaultValue, "defaultValue");
            Objects.requireNonNull(type, "type");
        }

        public boolean accepts(String value) {
            if (value == null || value.isBlank()) {
                return false;
            }
            return switch (type) {
                case BOOLEAN -> "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
                case NUMBER -> NUMBER.matcher(value).matches() && Double.isFinite(
                        Double.parseDouble(value.replaceFirst("[fFdDuUlL]+$", "")));
                case TEXT -> true;
            };
        }
    }
}
