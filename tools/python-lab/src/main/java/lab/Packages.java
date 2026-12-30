package lab;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.python.embedding.GraalPyResources;

import java.nio.file.Path;
import java.util.Map;

/** Imports a package in embedded GraalPy and does a little typical work with it. */
public final class Packages {
    private static final Map<String, String> WORK = Map.of(
            "numpy", """
                    import numpy as np
                    x = np.random.default_rng(1).normal(size=(2000, 50))
                    print('numpy', np.__version__, np.cov(x.T).shape, float(np.linalg.eigvalsh(np.cov(x.T))[0]) > 0)
                    """,
            "pandas", """
                    import pandas as pd, numpy as np
                    i = pd.date_range('2024-01-01', periods=750, freq='B')
                    f = pd.DataFrame({'close': 100 + np.random.default_rng(1).normal(size=750).cumsum()}, index=i)
                    f['r'] = f['close'].pct_change(); f['sma'] = f['close'].rolling(20).mean()
                    print('pandas', pd.__version__, f.groupby(f.index.dayofweek)['r'].mean().round(5).tolist())
                    print(f.resample('ME').last().tail(3).to_string())
                    """,
            "scipy", "import scipy; from scipy import stats; print('scipy', scipy.__version__, stats.linregress(range(9), range(9)).slope)\n",
            "matplotlib", """
                    import matplotlib; matplotlib.use('Agg')
                    import matplotlib.pyplot as plt, io
                    plt.plot([1, 3, 2]); b = io.BytesIO(); plt.savefig(b, format='png'); print('matplotlib', matplotlib.__version__, len(b.getvalue()))
                    """,
            "statsmodels", "import statsmodels.api as sm, statsmodels; print('statsmodels', statsmodels.__version__)\n",
            "sklearn", "import sklearn; from sklearn.linear_model import LinearRegression; print('sklearn', sklearn.__version__)\n");

    public static void main(String[] args) {
        long start = System.nanoTime();
        for (String name : args[1].split(",")) {
            try (Context context = GraalPyResources.contextBuilder(Path.of(args[0])).allowAllAccess(true)
                    .option("engine.WarnInterpreterOnly", "false").build()) {
                context.eval("python", "import sys");
                seconds("context ready", start);
                for (int round = 1; round <= 3; round++) {
                    long begin = System.nanoTime();
                    context.eval("python", WORK.get(name));
                    seconds(name + " round " + round, begin);
                }
                System.out.println("RESULT " + name + " OK");
            } catch (PolyglotException | IllegalStateException failure) {
                System.out.println("RESULT " + name + " FAILED: " + String.valueOf(failure.getMessage()).lines().limit(6).toList());
            }
        }
        Runtime runtime = Runtime.getRuntime();
        System.out.printf("heap used %.0f MB%n", (runtime.totalMemory() - runtime.freeMemory()) / 1048576.0);
    }

    static void seconds(String what, long since) {
        System.out.printf("%s: %.2f s%n", what, (System.nanoTime() - since) / 1e9);
    }
}
