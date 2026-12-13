package mezz.jei.api.gui.buttons;
import mezz.jei.api.gui.drawable.IDrawable;
public interface IButtonState { void setIcon(IDrawable icon); void setActive(boolean v); void setVisible(boolean v); void setForcePressed(boolean v); }
