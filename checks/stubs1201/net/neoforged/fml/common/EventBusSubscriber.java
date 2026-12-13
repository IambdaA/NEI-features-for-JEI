package net.neoforged.fml.common;
import java.lang.annotation.*;
import net.neoforged.api.distmarker.Dist;
@Retention(RetentionPolicy.RUNTIME) public @interface EventBusSubscriber { String modid() default ""; Dist[] value() default {}; }
