package mezz.jei.api.recipe;
import java.util.Collection;
import java.util.stream.Stream;
public interface IRecipeLookup<R> { IRecipeLookup<R> limitFocus(Collection<? extends IFocus<?>> f); IRecipeLookup<R> includeHidden(); Stream<R> get(); }
