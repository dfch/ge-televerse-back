// SPDX-FileCopyrightText: 2026 Ronald Rink, http://d-fens.ch
// SPDX-License-Identifier: Apache-2.0

package ch.ge.ael.geteleverse.testutil;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Capture du journal {@code antivirus} le temps d'un test : {@link #start()}
 * avant, {@link #close()} après.
 */
public final class AntivirusLogCapture implements AutoCloseable {

    private final Logger logger = (Logger) LoggerFactory.getLogger("antivirus");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private AntivirusLogCapture() {
        appender.start();
        logger.addAppender(appender);
    }

    public static AntivirusLogCapture start() {
        return new AntivirusLogCapture();
    }

    /** Messages formatés du niveau donné, dans l'ordre. */
    public List<String> lines(Level level) {
        return appender.list.stream().filter(e -> e.getLevel() == level).map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Override
    public void close() {
        logger.detachAppender(appender);
    }
}
