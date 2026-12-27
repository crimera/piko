package app.morphe.extension.newx.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

public class InAppBrowserMenuTest {
    @Test
    public void copiedHandlerClosesTheMenuWithoutSendingTheOriginalEvent() throws ReflectiveOperationException {
        List<Object> events = new ArrayList<>();
        MenuState state = new MenuState();
        Function0<?> original = new RowClick(recordInto(events), state, (byte) 1);

        List<Object> redirected = new ArrayList<>();
        InAppBrowserMenu.withEventReceiver(original, recordInto(redirected)).invoke();

        assertEquals(1, state.closed);
        assertEquals(List.of(), events);
        assertEquals(List.of("open in browser"), redirected);
    }

    @Test
    public void refusesHandlersWhoseCapturesAreAmbiguous() throws ReflectiveOperationException {
        assertNull(InAppBrowserMenu.withEventReceiver(
                new AmbiguousClick(event -> null, event -> null), event -> null));
    }

    @Test
    public void rowBelowAnotherAddedRowClosesTheMenuAndRunsOnlyItsOwnAction() {
        List<Object> events = new ArrayList<>();
        List<String> actions = new ArrayList<>();
        MenuState state = new MenuState();
        Function0<?> original = new RowClick(recordInto(events), state, (byte) 1);

        Function0<?> first = InAppBrowserMenu.clickHandler(original, () -> actions.add("first"));
        Function0<?> second = InAppBrowserMenu.clickHandler(first, () -> actions.add("second"));
        second.invoke();

        assertEquals(1, state.closed);
        assertEquals(List.of(), events);
        assertEquals(List.of("second"), actions);
    }

    private static Function1<Object, Object> recordInto(List<Object> events) {
        return event -> {
            events.add(event);
            return null;
        };
    }

    private static final class MenuState {
        int closed;
    }

    /** Shaped like the class that R8 merges X's menu lambdas into. */
    private static final class RowClick implements Function0<Object> {
        private final byte id;
        private final Function1<Object, Object> events;
        private final MenuState state;

        RowClick(Function1<Object, Object> events, MenuState state, byte id) {
            this.events = events;
            this.state = state;
            this.id = id;
        }

        @Override
        public Object invoke() {
            if (id != 1) throw new AssertionError("Wrong lambda");
            state.closed++;
            return events.invoke("open in browser");
        }
    }

    private static final class AmbiguousClick implements Function0<Object> {
        private final Function1<Object, Object> first;
        private final Function1<Object, Object> second;

        AmbiguousClick(Function1<Object, Object> first, Function1<Object, Object> second) {
            this.first = first;
            this.second = second;
        }

        @Override
        public Object invoke() {
            return first.invoke(second);
        }
    }
}
