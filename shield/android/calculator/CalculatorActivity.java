package local.shield;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.math.BigDecimal;
import java.math.MathContext;

public final class CalculatorActivity extends Activity {
    private EditText operand(LinearLayout panel, String label) {
        EditText input = new EditText(this);
        input.setHint(label);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                           | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setFilters(new InputFilter[] { new InputFilter.LengthFilter(18) });
        panel.addView(input);
        return input;
    }

    private static BigDecimal decimal(EditText input) {
        String value = input.getText().toString();
        if (value.length() > 18 || !value.matches("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)"))
            throw new NumberFormatException();
        return new BigDecimal(value);
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Policy.allowed(1, 0, 0)) { finish(); return; }
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(40,100,40,80);
        EditText a = operand(panel, "First number");
        EditText c = operand(panel, "Second number");
        TextView result = new TextView(this);
        result.setTextSize(26);
        result.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        for (String op : new String[]{"Add", "Subtract", "Multiply", "Divide"}) {
            Button button = new Button(this);
            button.setText(op);
            panel.addView(button);
            button.setOnClickListener(view -> {
                try {
                    BigDecimal x = decimal(a);
                    BigDecimal y = decimal(c);
                    BigDecimal value = op.equals("Add") ? x.add(y)
                            : op.equals("Subtract") ? x.subtract(y)
                            : op.equals("Multiply") ? x.multiply(y)
                            : x.divide(y, MathContext.DECIMAL64);
                    result.setText(value.stripTrailingZeros().toPlainString());
                } catch (ArithmeticException | NumberFormatException e) {
                    result.setText("Check both numbers and the divisor.");
                }
            });
        }
        panel.addView(result);
        setContentView(panel);
    }
}
