package cz.maramat.ui.params;

import cz.maramat.model.params.ParamSpec;

import javax.swing.JComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Editor of one block parameter, built by {@link ParamEditors}. */
public final class ParamEditor {
    private final ParamSpec spec;
    private final JComponent component;
    private final JComponent control;
    private final Supplier<String> getter;
    private final Consumer<String> setter;
    private final List<Runnable> listeners = new ArrayList<>();
    Runnable onEnabled = () -> {};
    Runnable onRefresh = () -> {};

    ParamEditor(ParamSpec spec, JComponent component, JComponent control, Supplier<String> getter, Consumer<String> setter) {
        this.spec = spec;
        this.component = component;
        this.control = control;
        this.getter = getter;
        this.setter = setter;
    }

    public ParamSpec spec() {
        return spec;
    }

    /** What to put in the form, the control plus its unit. */
    public JComponent component() {
        return component;
    }

    /** The control itself. */
    public JComponent control() {
        return control;
    }

    /** Value in the stored form. */
    public String value() {
        return getter.get();
    }

    public void setValue(String v) {
        setter.accept(v);
    }

    public void setEnabled(boolean on) {
        control.setEnabled(on);
        onEnabled.run();
    }

    public boolean isEnabled() {
        return control.isEnabled();
    }

    public void addChangeListener(Runnable r) {
        listeners.add(r);
    }

    void fireChanged() {
        for (Runnable r : List.copyOf(listeners)) r.run();
    }

    /** Recomputes options and highlights, for example after a sibling parameter changed. */
    public void refresh() {
        onRefresh.run();
    }
}
