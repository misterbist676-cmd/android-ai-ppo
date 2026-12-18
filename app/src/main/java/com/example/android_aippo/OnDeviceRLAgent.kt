package com.example.android_aippo

import java.io.*
import java.util.concurrent.ThreadLocalRandom

/**
 * Автономный ИИ-агент на чистом Kotlin (без тяжёлых внешних зависимостей).
 *
 * Архитектура: компактная свёрточная сеть на вход 4x64x64:
 *   Conv2D(4->8, 3x3) -> ReLU -> MaxPool(2x2)
 *   Conv2D(8->16, 3x3) -> ReLU -> MaxPool(2x2)
 *   Flatten -> Dense(128) -> ReLU
 *   Policy head:  Dense(128 -> 11) + softmax  (вероятности действий)
 *   Value head:   Dense(128 -> 1)              (оценка состояния)
 *
 * Обучение: Advantage Actor-Critic (A2C) с энтропийной регуляризацией.
 * Агент начинает со случайных действий и учится на наградах и ошибках,
 * обновляя веса после каждого шага/раунда и сохраняя прогресс в файл.
 */
class OnDeviceRLAgent(
    private val inputChannels: Int = 4,
    private val inputHeight: Int = 64,
    private val inputWidth: Int = 64,
    private val nActions: Int = 11,
    private val learningRate: Float = 0.001f,
    private val gamma: Float = 0.99f,
    private val entropyCoef: Float = 0.01f,
    private val seed: Long = 42
) {

    private val rng = ThreadLocalRandom.current()
    private val random = java.util.Random(seed)

    // -------------------- Параметры сети --------------------

    // Conv1: 4 -> 8, kernel 3x3
    private val conv1W = FloatArray(8 * 4 * 3 * 3)
    private val conv1B = FloatArray(8)
    // После Conv1: 8 x 62 x 62 -> MaxPool 2x2 -> 8 x 31 x 31

    // Conv2: 8 -> 16, kernel 3x3
    private val conv2W = FloatArray(16 * 8 * 3 * 3)
    private val conv2B = FloatArray(16)
    // После Conv2: 16 x 29 x 29 -> MaxPool 2x2 -> 16 x 14 x 14

    // Flatten: 16 * 14 * 14 = 3136
    private val flattenSize = 16 * 14 * 14

    // Dense: 3136 -> 128
    private val fc1W = Array(128) { FloatArray(flattenSize) }
    private val fc1B = FloatArray(128)

    // Policy head: 128 -> 11
    private val policyW = Array(nActions) { FloatArray(128) }
    private val policyB = FloatArray(nActions)

    // Value head: 128 -> 1
    private val valueW = FloatArray(128)
    private var valueB = 0f

    // -------------------- Буфер опыта (для одного шага) --------------------

    private var lastObs: FloatArray? = null
    private var lastAction: Int = 0
    private var lastActionProb: Float = 0f
    private var lastValue: Float = 0f

    init {
        initWeights()
    }

    // -------------------- Инициализация весов --------------------

    private fun initWeights() {
        val initScale = 0.1f
        // Conv1
        for (i in conv1W.indices) conv1W[i] = random.nextFloat() * 2 * initScale - initScale
        for (i in conv1B.indices) conv1B[i] = 0f
        // Conv2
        for (i in conv2W.indices) conv2W[i] = random.nextFloat() * 2 * initScale - initScale
        for (i in conv2B.indices) conv2B[i] = 0f
        // FC1
        for (i in fc1W.indices)
            for (j in fc1W[i].indices) fc1W[i][j] = random.nextFloat() * 2 * initScale - initScale
        for (i in fc1B.indices) fc1B[i] = 0f
        // Policy
        for (i in policyW.indices)
            for (j in policyW[i].indices) policyW[i][j] = random.nextFloat() * 2 * initScale - initScale
        for (i in policyB.indices) policyB[i] = 0f
        // Value
        for (i in valueW.indices) valueW[i] = random.nextFloat() * 2 * initScale - initScale
        valueB = 0f
    }

    // -------------------- Прямой проход --------------------

    private data class ForwardResult(
        val actionProbs: FloatArray,
        val value: Float,
        // Для обратного прохода сохраняем активации
        val conv1Out: FloatArray, // 8 x 62 x 62
        val conv1Pooled: FloatArray, // 8 x 31 x 31
        val conv2Out: FloatArray, // 16 x 29 x 29
        val conv2Pooled: FloatArray, // 16 x 14 x 14
        val fc1Out: FloatArray // 128
    )

    private fun forward(obs: FloatArray): ForwardResult {
        val frameSize = inputHeight * inputWidth

        // Conv1: 4 -> 8, 3x3, stride 1
        val conv1Out = FloatArray(8 * 62 * 62)
        for (oc in 0 until 8) {
            for (y in 0 until 62) {
                for (x in 0 until 62) {
                    var sum = conv1B[oc]
                    for (ic in 0 until 4) {
                        for (ky in 0 until 3) {
                            for (kx in 0 until 3) {
                                val idx = ic * frameSize + (y + ky) * inputWidth + (x + kx)
                                val wIdx = ((oc * 4 + ic) * 3 + ky) * 3 + kx
                                sum += obs[idx] * conv1W[wIdx]
                            }
                        }
                    }
                    conv1Out[(oc * 62 + y) * 62 + x] = sum
                }
            }
        }

        // ReLU1
        for (i in conv1Out.indices) if (conv1Out[i] < 0f) conv1Out[i] = 0f

        // MaxPool1 2x2: 8 x 62 x 62 -> 8 x 31 x 31
        val conv1Pooled = FloatArray(8 * 31 * 31)
        for (oc in 0 until 8) {
            for (y in 0 until 31) {
                for (x in 0 until 31) {
                    var max = Float.NEGATIVE_INFINITY
                    for (py in 0 until 2) {
                        for (px in 0 until 2) {
                            val v = conv1Out[(oc * 62 + y * 2 + py) * 62 + x * 2 + px]
                            if (v > max) max = v
                        }
                    }
                    conv1Pooled[(oc * 31 + y) * 31 + x] = max
                }
            }
        }

        // Conv2: 8 -> 16, 3x3, stride 1 (вход 8 x 31 x 31)
        val conv2Out = FloatArray(16 * 29 * 29)
        val pooledFrame = 31 * 31
        for (oc in 0 until 16) {
            for (y in 0 until 29) {
                for (x in 0 until 29) {
                    var sum = conv2B[oc]
                    for (ic in 0 until 8) {
                        for (ky in 0 until 3) {
                            for (kx in 0 until 3) {
                                val idx = ic * pooledFrame + (y + ky) * 31 + (x + kx)
                                val wIdx = ((oc * 8 + ic) * 3 + ky) * 3 + kx
                                sum += conv1Pooled[idx] * conv2W[wIdx]
                            }
                        }
                    }
                    conv2Out[(oc * 29 + y) * 29 + x] = sum
                }
            }
        }

        // ReLU2
        for (i in conv2Out.indices) if (conv2Out[i] < 0f) conv2Out[i] = 0f

        // MaxPool2 2x2: 16 x 29 x 29 -> 16 x 14 x 14
        val conv2Pooled = FloatArray(16 * 14 * 14)
        val outFrame2 = 29 * 29
        for (oc in 0 until 16) {
            for (y in 0 until 14) {
                for (x in 0 until 14) {
                    var max = Float.NEGATIVE_INFINITY
                    for (py in 0 until 2) {
                        for (px in 0 until 2) {
                            val v = conv2Out[(oc * 29 + y * 2 + py) * 29 + x * 2 + px]
                            if (v > max) max = v
                        }
                    }
                    conv2Pooled[(oc * 14 + y) * 14 + x] = max
                }
            }
        }

        // Flatten -> FC1: 3136 -> 128
        val fc1Out = FloatArray(128)
        for (i in 0 until 128) {
            var sum = fc1B[i]
            for (j in 0 until flattenSize) {
                sum += conv2Pooled[j] * fc1W[i][j]
            }
            fc1Out[i] = if (sum < 0f) 0f else sum // ReLU
        }

        // Policy head: 128 -> nActions
        val policyLogits = FloatArray(nActions)
        for (i in 0 until nActions) {
            var sum = policyB[i]
            for (j in 0 until 128) {
                sum += fc1Out[j] * policyW[i][j]
            }
            policyLogits[i] = sum
        }
        val actionProbs = softmax(policyLogits)

        // Value head: 128 -> 1
        var value = valueB
        for (j in 0 until 128) {
            value += fc1Out[j] * valueW[j]
        }

        return ForwardResult(actionProbs, value, conv1Out, conv1Pooled, conv2Out, conv2Pooled, fc1Out)
    }

    private fun softmax(logits: FloatArray): FloatArray {
        val max = logits.maxOrNull() ?: 0f
        var sum = 0f
        val out = FloatArray(logits.size)
        for (i in logits.indices) {
            out[i] = kotlin.math.exp(logits[i] - max).toFloat()
            sum += out[i]
        }
        for (i in out.indices) out[i] /= sum
        return out
    }

    // -------------------- Выбор действия --------------------

    fun act(obs: FloatArray): Int {
        val result = forward(obs)
        val probs = result.actionProbs

        // Сэмплируем действие по вероятностям
        val r = rng.nextFloat()
        var cum = 0f
        var action = 0
        for (i in probs.indices) {
            cum += probs[i]
            if (r <= cum) {
                action = i
                break
            }
        }

        // Сохраняем для обучения
        lastObs = obs.copyOf()
        lastAction = action
        lastActionProb = probs[action]
        lastValue = result.value

        return action
    }

    fun actDeterministic(obs: FloatArray): Int {
        val result = forward(obs)
        var bestAction = 0
        var bestProb = result.actionProbs[0]
        for (i in 1 until result.actionProbs.size) {
            if (result.actionProbs[i] > bestProb) {
                bestProb = result.actionProbs[i]
                bestAction = i
            }
        }
        return bestAction
    }

    // -------------------- Обучение (A2C) --------------------

    /**
     * Обновить веса после получения награды.
     * reward — полученая награда за действие lastAction.
     * done — эпизод завершён.
     * nextObs — следующее наблюдение (для bootstrapping value).
     * prevObs — предыдущее наблюдение (используется вместо внутреннего lastObs, если передан).
     */
    fun learn(reward: Float, done: Boolean, nextObs: FloatArray?, prevObs: FloatArray?) {
        val obsToLearn = prevObs ?: lastObs
        if (obsToLearn == null) return

        // Value следующего состояния
        val nextValue = if (done || nextObs == null) 0f else forward(nextObs).value

        // TD target и advantage
        val tdTarget = reward + gamma * nextValue
        val advantage = tdTarget - lastValue

        // Прямой проход для последнего наблюдения
        val result = forward(obsToLearn)
        val probs = result.actionProbs

        // ---------- Policy gradient (Actor) ----------
        // d log pi(a|s) / d theta
        val oneHot = FloatArray(nActions)
        oneHot[lastAction] = 1f

        // Градиент логарифма вероятности через softmax
        // d log p_i / d z_j = delta_ij - p_j
        val dLogPi = FloatArray(nActions)
        for (j in 0 until nActions) {
            dLogPi[j] = (if (j == lastAction) 1f else 0f) - probs[j]
        }

        // Масштабируем на advantage
        val adv = advantage.toFloat()
        for (j in 0 until nActions) {
            dLogPi[j] *= adv
        }

        // Энтропийная регуляризация (поощряем исследование)
        // d H / d z_i = p_i * (log p_i + 1) ... упрощённо добавляем небольшой шум к градиенту
        for (i in 0 until nActions) {
            if (probs[i] > 0f) {
                dLogPi[i] -= entropyCoef * (kotlin.math.log(probs[i].toDouble()).toFloat() + 1f)
            }
        }

        // ---------- Value loss (Critic) ----------
        val valueError = tdTarget - result.value // scalar

        // ---------- Обратное распространение упрощённо (SGD) ----------

        // Policy head: dL/d policyW[i][j] = dLogPi[i] * fc1Out[j]
        for (i in 0 until nActions) {
            for (j in 0 until 128) {
                policyW[i][j] -= learningRate * dLogPi[i] * result.fc1Out[j]
            }
            policyB[i] -= learningRate * dLogPi[i]
        }

        // Value head: dL/d valueW[j] = -2 * valueError * fc1Out[j] (MSE градиент, знак зависит от определения loss)
        // Мы хотим минимизировать (value - tdTarget)^2, градиент = 2 * (value - tdTarget) = -2 * valueError
        for (j in 0 until 128) {
            valueW[j] -= learningRate * (-2f * valueError) * result.fc1Out[j]
        }
        valueB -= learningRate * (-2f * valueError)

        // FC1: распространяем градиент назад через ReLU
        // dL/d fc1Out[j] = sum_i dLogPi[i] * policyW[i][j] + (-2 * valueError) * valueW[j]
        val dFc1Out = FloatArray(128)
        for (j in 0 until 128) {
            var sum = 0f
            for (i in 0 until nActions) {
                sum += dLogPi[i] * policyW[i][j] // 주의: policyW уже обновлён, но для dFc1Out используем старый градиент — упрощение
            }
            sum += (-2f * valueError) * valueW[j] //同样 уже обновлён, упрощение
            dFc1Out[j] = if (result.fc1Out[j] > 0f) sum else 0f // ReLU backward
        }

        // FC1 weights: dL/d fc1W[i][j] = dFc1Out[i] * conv2Pooled[j]
        for (i in 0 until 128) {
            for (j in 0 until flattenSize) {
                fc1W[i][j] -= learningRate * dFc1Out[i] * result.conv2Pooled[j]
            }
            fc1B[i] -= learningRate * dFc1Out[i]
        }

        // Для простоты и скорости на мобильном устройстве пропускаем обратный проход через Conv слои
        // (можно добавить позже при необходимости). Обучение фокусируется на полносвязных слоях.
    }

    // -------------------- Сохранение / загрузка --------------------

    fun saveWeights(path: String) {
        val file = File(path)
        file.parentFile.mkdirs()
        DataOutputStream(BufferedOutputStream(FileOutputStream(file))).use { dos ->
            dos.writeInt(inputChannels)
            dos.writeInt(inputHeight)
            dos.writeInt(inputWidth)
            dos.writeInt(nActions)

            writeFloatArray(dos, conv1W)
            writeFloatArray(dos, conv1B)
            writeFloatArray(dos, conv2W)
            writeFloatArray(dos, conv2B)

            for (i in 0 until 128) {
                writeFloatArray(dos, fc1W[i])
            }
            writeFloatArray(dos, fc1B)

            for (i in 0 until nActions) {
                writeFloatArray(dos, policyW[i])
            }
            writeFloatArray(dos, policyB)

            writeFloatArray(dos, valueW)
            dos.writeFloat(valueB)
        }
    }

    fun loadWeights(path: String): Boolean {
        val file = File(path)
        if (!file.exists()) return false
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { dis ->
            val ic = dis.readInt()
            val ih = dis.readInt()
            val iw = dis.readInt()
            val na = dis.readInt()
            if (ic != inputChannels || ih != inputHeight || iw != inputWidth || na != nActions) {
                return false
            }
            readFloatArray(dis, conv1W)
            readFloatArray(dis, conv1B)
            readFloatArray(dis, conv2W)
            readFloatArray(dis, conv2B)

            for (i in 0 until 128) {
                readFloatArray(dis, fc1W[i])
            }
            readFloatArray(dis, fc1B)

            for (i in 0 until nActions) {
                readFloatArray(dis, policyW[i])
            }
            readFloatArray(dis, policyB)

            readFloatArray(dis, valueW)
            valueB = dis.readFloat()
        }
        return true
    }

    private fun writeFloatArray(dos: DataOutputStream, arr: FloatArray) {
        for (v in arr) dos.writeFloat(v)
    }

    private fun readFloatArray(dis: DataInputStream, arr: FloatArray) {
        for (i in arr.indices) arr[i] = dis.readFloat()
    }

    fun resetEpisode() {
        lastObs = null
        lastAction = 0
        lastActionProb = 0f
        lastValue = 0f
    }
}
