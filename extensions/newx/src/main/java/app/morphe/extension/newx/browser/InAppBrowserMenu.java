/*
 * Copyright (C) 2026 piko <https://github.com/crimera/piko>
 *
 * See the included NOTICE file for GPLv3 §7(b) terms that apply to this code.
 */

package app.morphe.extension.newx.browser;

import androidx.annotation.Nullable;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

import app.morphe.extension.newx.settings.NewXLogger;

/** Click handling for the rows that patches add to the menu of X's in-app browser. */
public final class InAppBrowserMenu {
    private InAppBrowserMenu() {
    }

    /**
     * Creates the click handler of an added row, which closes the menu and runs {@code action}.
     *
     * @param originalClick the handler of the row above. X's own handlers close the menu and then
     *                      send that row's event, so a copy with another event receiver closes
     *                      the menu for the added row.
     */
    public static Function0<?> clickHandler(Function0<?> originalClick, Runnable action) {
        // The row above may be an added one too, which still knows X's handler.
        Function0<?> nativeClick = originalClick instanceof RowClick row ? row.nativeClick : originalClick;
        return new RowClick(nativeClick, action);
    }

    private static final class RowClick implements Function0<Object> {
        final Function0<?> nativeClick;
        private final Runnable action;

        RowClick(Function0<?> nativeClick, Runnable action) {
            this.nativeClick = nativeClick;
            this.action = action;
        }

        @Override
        public Object invoke() {
            closeMenu(nativeClick);
            action.run();
            // Compose expects Unit but ignores the value.
            return null;
        }
    }

    private static void closeMenu(Function0<?> originalClick) {
        try {
            Function0<?> closeOnly = withEventReceiver(originalClick, new Function1<Object, Object>() {
                @Override
                public Object invoke(Object event) {
                    return null;
                }
            });
            if (closeOnly != null) closeOnly.invoke();
        } catch (Exception exception) {
            // The menu stays open behind the dialog, which is only untidy.
            NewXLogger.printInfo(() -> "Could not close the in-app browser menu", exception);
        }
    }

    /**
     * Copies a compiler-generated lambda with its captured {@code Function1} replaced. Returns null
     * when the captured values cannot be matched to a constructor by type.
     */
    @Nullable
    static Function0<?> withEventReceiver(Function0<?> lambda, Function1<?, ?> receiver)
            throws ReflectiveOperationException {
        List<Field> captured = new ArrayList<>();
        for (Field field : lambda.getClass().getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) captured.add(field);
        }
        for (Constructor<?> constructor : lambda.getClass().getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length != captured.size()) continue;
            Object[] arguments = new Object[types.length];
            List<Field> remaining = new ArrayList<>(captured);
            boolean replaced = false;
            for (int index = 0; index < types.length; index++) {
                Field match = takeOnlyFieldOfType(remaining, types[index]);
                if (match == null) break;
                match.setAccessible(true);
                boolean isReceiver = match.getType() == Function1.class;
                arguments[index] = isReceiver ? receiver : match.get(lambda);
                replaced |= isReceiver;
            }
            if (!remaining.isEmpty() || !replaced) continue;
            constructor.setAccessible(true);
            return (Function0<?>) constructor.newInstance(arguments);
        }
        return null;
    }

    @Nullable
    private static Field takeOnlyFieldOfType(List<Field> fields, Class<?> type) {
        Field match = null;
        for (Iterator<Field> iterator = fields.iterator(); iterator.hasNext(); ) {
            Field field = iterator.next();
            if (field.getType() != type) continue;
            // Two captures of one type cannot be told apart.
            if (match != null) return null;
            match = field;
        }
        if (match != null) fields.remove(match);
        return match;
    }
}
