/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.utils;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares an insert statement on a JDBC repository method.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Insert {
    /**
     * Returns the SQL insert executed by the repository proxy.
     *
     * @return the SQL insert statement
     */
    String value();

    /**
     * Indicates that the proxy should request the generated database key.
     *
     * @return {@code true} when the proxy should retrieve the generated key
     */
    boolean generatedKey() default false;
}
